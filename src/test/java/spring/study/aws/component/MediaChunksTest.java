package spring.study.aws.component;

import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Random;
import static org.assertj.core.api.Assertions.*;

class MediaChunksTest {
    @Test
    void readsOnlyTheBlocksThatCoverTheRequestedRange() throws IOException {
        byte[] key = new byte[32];
        byte[] data = new byte[2 * MediaChunks.BLOCK + 13];
        new Random(42).nextBytes(data);
        var stored = new ByteArrayOutputStream();
        MediaChunks.encrypt(new ByteArrayInputStream(data), stored, key, data.length);
        byte[] bytes = stored.toByteArray();
        assertThat(MediaChunks.plainLength(bytes.length)).isEqualTo(data.length);
        assertThat(read(bytes, key, data.length, 0, data.length - 1)).isEqualTo(data);
        for (int start : new int[]{0, MediaChunks.BLOCK - 3, MediaChunks.BLOCK, data.length - 1}) {
            int end = Math.min(data.length - 1, start + 6);
            assertThat(read(bytes, key, data.length, start, end)).isEqualTo(Arrays.copyOfRange(data, start, end + 1));
        }
        bytes[20] ^= 1;
        assertThatThrownBy(() -> read(bytes, key, data.length, 0, 10)).isInstanceOf(IOException.class);
        assertThat(read(bytes, key, data.length, MediaChunks.BLOCK, data.length - 1))
                .isEqualTo(Arrays.copyOfRange(data, MediaChunks.BLOCK, data.length));
    }

    private byte[] read(byte[] stored, byte[] key, int size, int start, int end) throws IOException {
        String[] offsets = MediaChunks.storedRange(size, start, end).substring("bytes=".length()).split("-");
        int first = Integer.parseInt(offsets[0]);
        int last = Integer.parseInt(offsets[1]);
        var input = new ByteArrayInputStream(stored, first, last - first + 1);
        var output = new ByteArrayOutputStream();
        MediaChunks.decrypt(input, output, key, size, start, end);
        assertThat(input.available()).isZero();
        return output.toByteArray();
    }
}
