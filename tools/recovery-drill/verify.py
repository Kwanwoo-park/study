"""Restore a SQL dump and S3 export into a disposable local recovery instance."""

import argparse
from contextlib import contextmanager
import gzip
from hashlib import sha256
import os
from pathlib import Path
import shutil
import subprocess
from tempfile import TemporaryDirectory
from time import monotonic, sleep
from urllib.parse import unquote, urlsplit


@contextmanager
def mysql_instance(root):
    data = root / "data"
    socket = root / "mysql.sock"
    server = ["mysqld", "--no-defaults", f"--datadir={data}"]
    cli = ["mysql", "--no-defaults", "--no-login-paths", "--protocol=socket",
           f"--socket={socket}", "--user=root", "--batch", "--skip-column-names"]
    with (root / "mysql.log").open("w+") as diagnostic:
        initialized = subprocess.run(server + ["--initialize-insecure"], stdout=diagnostic, stderr=diagnostic, check=False)
        if initialized.returncode:
            diagnostic.seek(0)
            raise RuntimeError("Sandbox MySQL initialization failed\n" + "".join(diagnostic.readlines()[-12:]))
        process = subprocess.Popen(server + ["--skip-networking", f"--socket={socket}",
                                             f"--pid-file={root / 'pid'}", "--mysqlx=0", "--local-infile=0",
                                             "--event-scheduler=OFF", "--skip-log-bin"],
                                   stdout=diagnostic, stderr=diagnostic)
        try:
            deadline = monotonic() + 30
            while monotonic() < deadline:
                if process.poll() is not None:
                    diagnostic.seek(0)
                    raise RuntimeError("Sandbox MySQL exited: " + diagnostic.readlines()[-1].strip())
                ready = subprocess.run(cli + ["--execute=SELECT 1"], stdout=subprocess.DEVNULL,
                                       stderr=subprocess.DEVNULL, check=False)
                if ready.returncode == 0:
                    break
                sleep(0.2)
            else:
                raise RuntimeError("Sandbox MySQL did not become ready")
            yield cli
        finally:
            if process.poll() is None:
                process.terminate()
                try:
                    process.wait(timeout=15)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()


def fixture(root, cli):
    source = root / "fixture-s3"
    for key in ("fixture.jpg", "private/board-video/fixture/16.mp4", "private/paid-board/blocks/fixture.png"):
        attachment = source / key
        attachment.parent.mkdir(parents=True, exist_ok=True)
        attachment.write_bytes(b"attachment fixture")
    subprocess.run(cli + ["--execute", """
        CREATE DATABASE drill_source;
        USE drill_source;
        CREATE TABLE board_img (id BIGINT PRIMARY KEY, img_src VARCHAR(500), photo_key VARBINARY(32));
        INSERT INTO board_img VALUES (1, 'https://example.test/fixture.jpg', NULL),
            (2, 'private/board-video/fixture/16.mp4', RANDOM_BYTES(32)),
            (3, 'private/paid-board/blocks/fixture.png', RANDOM_BYTES(32));
    """], check=True)
    dump = root / "fixture.sql"
    dump_cli = ["mysqldump", "--no-defaults", "--no-login-paths", "--protocol=socket",
                f"--socket={root / 'mysql.sock'}", "--user=root", "--no-tablespaces", "--single-transaction",
                "--set-gtid-purged=OFF", "--hex-blob", "drill_source"]
    with dump.open("wb") as output:
        subprocess.run(dump_cli, stdout=output, check=True)
    return dump, source


def attachment_hashes(directory):
    result = {}
    for path in directory.rglob("*"):
        if path.is_symlink():
            raise ValueError("Attachment exports must contain regular files")
        if path.is_file():
            with path.open("rb") as attachment:
                digest = sha256()
                for block in iter(lambda: attachment.read(1024 * 1024), b""):
                    digest.update(block)
            result[path.relative_to(directory).as_posix()] = digest.hexdigest()
    return result


def restore_objects(source, destination):
    before = attachment_hashes(source)
    shutil.copytree(source, destination)
    if before != attachment_hashes(destination):
        raise RuntimeError("Attachment checksums differ after restore")
    return set(before)


PROTECTED_MEDIA = ("private/board-video/", "private/paid-board/")


def s3_path(location, table=None):
    # Protected board attachments store literal S3 keys rather than delivery URLs.
    if table == "board_img" and location.startswith(PROTECTED_MEDIA):
        return location
    parsed = urlsplit(location)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return None
    if table == "member" and not parsed.hostname.endswith(".amazonaws.com"):
        return None
    path = parsed.path.lstrip("/")
    if parsed.hostname.startswith(("s3.", "s3-")) and parsed.hostname.endswith(".amazonaws.com"):
        path = path.partition("/")[2]
    return unquote(path) or None


def restore(cli, root, dump, attachments, admin_attachments):
    subprocess.run(cli + ["--execute=CREATE DATABASE drill_restored"], check=True)
    opener = gzip.open if dump.suffix == ".gz" else open
    with opener(dump, "rb") as source:
        process = subprocess.Popen(cli + ["drill_restored"], stdin=subprocess.PIPE)
        try:
            with process.stdin:
                shutil.copyfileobj(source, process.stdin)
        finally:
            result = process.wait()
        if result:
            raise RuntimeError("SQL restore failed")

    objects = restore_objects(attachments, root / "restored-s3")
    admin_objects = restore_objects(admin_attachments, root / "restored-admin-s3") if admin_attachments else None

    def query(statement):
        return subprocess.check_output(cli + ["drill_restored", "--execute=" + statement], text=True).splitlines()

    tables = set(query("SHOW TABLES"))
    references = set()
    protected = False
    for table, column in (("board_img", "img_src"), ("chat_message_img", "img_src"),
                          ("diary_image", "image_url"), ("collection", "img_src"), ("member", "profile")):
        if table not in tables:
            continue
        for location in query(f"SELECT {column} FROM {table}"):
            key = s3_path(location, table)
            if key:
                references.add(key)
                if table == "board_img" and location.startswith(PROTECTED_MEDIA):
                    protected = True
    missing = references - objects
    if missing:
        raise RuntimeError(f"{len(missing)} attachment keys are missing from the export")

    if protected:
        # Count bad rows in MySQL. Never print or export the decryption keys.
        paths = " OR ".join(f"img_src LIKE '{prefix}%'" for prefix in PROTECTED_MEDIA)
        invalid = int(query(f"SELECT COUNT(*) FROM board_img WHERE ({paths}) "
                            "AND (photo_key IS NULL OR OCTET_LENGTH(photo_key) <> 32)")[0])
        if invalid:
            raise RuntimeError(f"{invalid} protected attachments have missing or invalid decryption keys")

    if admin_objects is not None:
        if "admin_file" not in tables:
            raise RuntimeError("The restored schema does not contain the admin_file table")
        missing_admin = {f"admin-files/{id}" for id in query("SELECT id FROM admin_file")} - admin_objects
        if missing_admin:
            raise RuntimeError(f"{len(missing_admin)} admin file keys are missing from the export")
        print(f"Verified {len(admin_objects)} admin attachment checksums.")
    print(f"Restored MySQL dump. Verified {len(objects)} attachment checksums and {len(references)} attachment keys.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dump", type=Path)
    parser.add_argument("--attachments", type=Path)
    parser.add_argument("--admin-attachments", type=Path)
    args = parser.parse_args()
    if (args.dump is None) != (args.attachments is None):
        parser.error("--dump and --attachments must be provided together")
    if args.admin_attachments and args.dump is None:
        parser.error("--admin-attachments requires --dump and --attachments")
    os.umask(0o077)
    with TemporaryDirectory(prefix="study-drill-", dir="/tmp") as scratch:
        root = Path(scratch)
        with mysql_instance(root) as cli:
            dump, attachments = fixture(root, cli) if args.dump is None else (args.dump, args.attachments)
            restore(cli, root, dump, attachments, args.admin_attachments)


if __name__ == "__main__":
    main()
