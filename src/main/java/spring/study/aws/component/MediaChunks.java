package spring.study.aws.component;

import org.springframework.security.crypto.keygen.KeyGenerators;
import spring.study.common.component.ImageFiles;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;

/** Independent authenticated blocks let the player seek without downloading the preceding video. */
public final class MediaChunks {
    static final int BLOCK = 512 * 1024;
    private static final int IV = 12;
    private static final int TAG = 16;
    private static final int STORED_BLOCK = IV + BLOCK + TAG;

    private MediaChunks() {}

    public static void encrypt(InputStream source, OutputStream target, byte[] key, long size) throws IOException {
        byte[] plain = new byte[BLOCK];
        var nonces = KeyGenerators.secureRandom(IV);
        for (long offset = 0; offset < size; offset += BLOCK) {
            int count = (int) Math.min(BLOCK, size - offset);
            readFully(source, plain, count);
            byte[] iv = nonces.generateKey();
            target.write(iv);
            target.write(transform(Cipher.ENCRYPT_MODE, key, iv, size, offset, plain, count));
        }
        if (source.read() != -1) throw new IOException("첨부 파일 크기가 일치하지 않습니다.");
    }

    public static long plainLength(long storedSize) throws IOException {
        long blocks = (storedSize + STORED_BLOCK - 1) / STORED_BLOCK;
        long length = storedSize - blocks * (IV + TAG);
        if (length <= 0 || length <= (blocks - 1) * BLOCK || length > ImageFiles.MAX_BYTES)
            throw new IOException("첨부 파일 크기가 올바르지 않습니다.");
        return length;
    }

    public static String storedRange(long size, long start, long end) {
        if (start < 0 || start > end || end >= size) throw new IllegalArgumentException("잘못된 영상 범위입니다.");
        long first = start / BLOCK * STORED_BLOCK;
        long lastBlock = end / BLOCK;
        long last = lastBlock * STORED_BLOCK + IV + Math.min(BLOCK, size - lastBlock * BLOCK) + TAG - 1;
        return "bytes=" + first + "-" + last;
    }

    public static void decrypt(InputStream source, OutputStream target, byte[] key,
                        long size, long start, long end) throws IOException {
        byte[] iv = new byte[IV];
        byte[] encrypted = new byte[BLOCK + TAG];
        for (long offset = start / BLOCK * BLOCK; offset <= end; offset += BLOCK) {
            int count = (int) Math.min(BLOCK, size - offset);
            readFully(source, iv, IV);
            readFully(source, encrypted, count + TAG);
            byte[] plain = transform(Cipher.DECRYPT_MODE, key, iv, size, offset, encrypted, count + TAG);
            int from = (int) Math.max(0, start - offset);
            int to = (int) Math.min(count, end - offset + 1);
            target.write(plain, from, to - from);
        }
    }

    private static byte[] transform(int mode, byte[] key, byte[] iv, long size, long offset,
                                    byte[] data, int count) throws IOException {
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG * 8, iv));
            // Bind each block to its position and the original length. Each file has its own key.
            cipher.updateAAD(ByteBuffer.allocate(16).putLong(size).putLong(offset).array());
            return cipher.doFinal(data, 0, count);
        } catch (GeneralSecurityException invalid) {
            throw new IOException("첨부 파일 데이터를 처리할 수 없습니다.", invalid);
        }
    }

    private static void readFully(InputStream source, byte[] buffer, int count) throws IOException {
        if (source.readNBytes(buffer, 0, count) != count) throw new EOFException("첨부 파일 데이터가 누락되었습니다.");
    }
}
