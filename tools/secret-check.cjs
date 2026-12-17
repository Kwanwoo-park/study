'use strict';

const {execFileSync} = require('node:child_process');
const fs = require('node:fs');

const rules = [
    ['private key', /-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----/],
    ['provider token', /\b(?:(?:AKIA|ASIA)[A-Z0-9]{16}|(?:gh[pousr]_|github_pat_|xox[baprs]-|glpat-|sk-(?:proj-)?|AIza|npm_)[\w.-]{18,})/],
    ['bearer token', /\b(?:Bearer\s+[a-z0-9_.+/-]{20,}|eyJ[\w-]{8,}\.[\w-]{8,}\.[\w-]{8,})/i],
    ['URL credential', /\w+:\/\/[^/\s:@]+:[^/\s@$]+@|[?&]X-Amz-(?:Signature|Security-Token)=[\w%]{12,}/i],
    ['credential literal', /(?:password|passwd|secret|access[_-]?key|api[_-]?key|auth[_-]?token|client[_-]?secret|private[_-]?key)["']?\s*[:=]\s*["']?(?!\$\{|process\.env|System\.getenv|[-_*]{3}|example|dummy|test[-_])[\w/+!@.=-]{8,}(?=["'\s,;]|$)/i],
    ['personal contact', /[\w.+-]+@(?:gmail\.com|naver\.com|daum\.net|hotmail\.com|icloud\.com|kakao\.com)\b|\b01[016789][ -]\d{3,4}[ -]\d{4}\b|(?<!\d)\d{6}-[1-8]\d{6}(?!\d)/i]
];
const sensitivePath = /(?:^|\/)(?:\.env(?:\.(?!example$|sample$)[^/]+)?|application(?:-[\w.-]+)?\.(?:properties|ya?ml)|id_(?:rsa|ed25519)|credentials(?:\.json)?|.*\.(?:jks|p12|key|pem|pfx|keystore))$/i;
function inspectLine(file, number, line, report) {
    for (const [label, pattern] of rules) if (pattern.test(line)) report(file, number, label);
}
function inspect(patch, report) {
    let file, number;
    for (const line of patch.split(/\r?\n/)) {
        if (line.startsWith('diff --git ')) {
            file = line.slice(line.lastIndexOf(' b/') + 3);
            number = null;
        } else if (line.startsWith('+++ b/') && number === null) {
            file = line.slice(6);
            if (sensitivePath.test(file)) report(file, 0, 'private file');
        } else if (line.startsWith('Binary files ') || line.startsWith('rename to ') || line.startsWith('new file mode ')) {
            if (sensitivePath.test(file) && !line.endsWith('and /dev/null differ')) report(file, 0, 'private file');
        } else if (line.startsWith('@@ ')) {
            number = Number(line.match(/\+(\d+)/)[1]);
        } else if (number !== null && line.startsWith('+')) {
            inspectLine(file, number, line, report);
            number++;
        }
    }
}
function git(...args) {
    return execFileSync('git', ['-c', 'core.quotePath=false', ...args], {
        encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, stdio: ['ignore', 'pipe', 'pipe']
    });
}
function run(mode) {
    const findings = new Set();
    const report = (file, line, reason) => findings.add(file.replace(/[\x00-\x1f]/g, '?') + ':' + line + ' [' + reason + ']');
    const diff = ['--no-textconv','--no-ext-diff','--no-renames','--no-color','-U0'];
    const commits = new Set();
    function range(from, to) {
        if (![from, to].every(s => /^(?:[a-f0-9]{40}|[a-f0-9]{64})$/.test(s))) throw Error();
        if (/^0+$/.test(to)) return;
        const args = /^0+$/.test(from) ? [to, '--not', '--remotes'] : [from + '..' + to];
        if (mode === 'ci' && /^0+$/.test(from)) args.splice(1);
        for (const sha of git('rev-list', ...args).trim().split('\n')) if (sha) commits.add(sha);
    }
    if (mode === 'staged') inspect(git('diff', '--cached', ...diff), report);
    else if (mode === 'worktree') {
        inspect(git('diff', 'HEAD', ...diff), report);
        for (const file of git('ls-files', '--others', '--exclude-standard', '-z').split('\0').filter(Boolean)) {
            if (sensitivePath.test(file)) { report(file, 0, 'private file'); continue; }
            const info = fs.lstatSync(file);
            if (!info.isFile()) continue;
            if (info.size > 16 * 1024 * 1024) { report(file, 0, 'too large for local review'); continue; }
            const data = fs.readFileSync(file);
            if (!data.subarray(0, 8192).includes(0))
                data.toString('utf8').split(/\r?\n/).forEach((line, i) => inspectLine(file, i + 1, line, report));
        }
    }
    else if (mode === 'push') {
        for (const row of fs.readFileSync(0, 'utf8').trim().split(/\r?\n/).filter(Boolean)) {
            const [, to, , from] = row.split(' ');
            range(from, to);
        }
    } else if (mode === 'ci') range(process.env.CHECK_BASE, process.env.CHECK_HEAD);
    else throw Error();
    for (const sha of commits) {
        inspect(git('diff-tree', '-r', '--root', '-m', '-p', ...diff, sha), report);
        const message = git('log', '-1', '--format=%ae%n%ce%n%B', sha);
        for (const [label, pattern] of rules) if (pattern.test(message)) report('commit ' + sha.slice(0, 8), 0, label);
    }
    for (const item of findings) console.error(item);
    if (findings.size) process.exitCode = 1;
    else console.log('Secret check passed (' + mode + ').');
}
module.exports = {inspect};
if (require.main === module) {
    try { run(process.argv[2]); }
    catch { console.error('Secret check incomplete. Check Git history, Node version and diff size.'); process.exitCode = 2; }
}
