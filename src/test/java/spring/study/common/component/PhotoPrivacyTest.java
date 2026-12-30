package spring.study.common.component;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class PhotoPrivacyTest {
    @Test
    void jpegScansPreserveStuffedBytesAcrossBuffersAndDropCommentsBetweenScans() throws IOException {
        ByteArrayOutputStream input = new ByteArrayOutputStream();
        input.writeBytes(new byte[]{-1, -40, -1, -38, 0, 2}); // SOI, SOS
        input.writeBytes(new byte[65535]);
        input.writeBytes(new byte[]{-1, 0, -1, -48, 6}); // FF 00 straddles the scan buffer
        int comment = input.size();
        input.writeBytes(new byte[]{-1, -2, 0, 5, 'G', 'P', 'S'});
        byte[] tail = {-1, -38, 0, 2, 4, 1, -1, -39};
        input.writeBytes(tail);
        var file = new MockMultipartFile("file", input.toByteArray()) {
            @Override public byte[] getBytes() { throw new AssertionError("must read as a stream"); }
        };
        var output = new ByteArrayOutputStream() {
            @Override public void close() { throw new AssertionError("caller owns output"); }
        };
        PhotoPrivacy.write(file, output);
        byte[] expected = Arrays.copyOf(input.toByteArray(), comment + tail.length);
        System.arraycopy(tail, 0, expected, comment, tail.length);
        assertArrayEquals(expected, output.toByteArray());
        assertThrows(IOException.class, () -> PhotoPrivacy.clean(
                new MockMultipartFile("file", Arrays.copyOf(expected, expected.length - 1))));
    }
}
