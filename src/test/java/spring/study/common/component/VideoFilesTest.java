package spring.study.common.component;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VideoFilesTest {
    @Test
    void scrubsMetadataEvenAcrossSmallReadsWithoutMovingSamples() throws IOException {
        for (String name : new String[]{"movie.mp4", "camera.MOV"}) {
            byte[] movie = movie(name.endsWith("MOV") ? "qt  " : "isom", "vide", "avc1", 28);
            var file = file(name, movie);
            assertThat(VideoFiles.supported(file)).isTrue();
            var output = new ByteArrayOutputStream();
            try (InputStream clean = VideoFiles.clean(file)) {
                byte[] buffer = new byte[9];
                int size;
                while ((size = clean.read(buffer, 2, 5)) != -1) output.write(buffer, 2, size);
            }
            byte[] clean = output.toByteArray();
            assertThat(clean).hasSameSizeAs(movie);
            assertThat(Arrays.copyOfRange(clean, 28, 32)).containsExactly(1, 2, 3, 4);
            assertThat(new String(clean, StandardCharsets.ISO_8859_1))
                    .contains("free").doesNotContain("location", "device", "author");
            assertThat(VideoFiles.supported(file(name, clean))).isTrue();
        }
    }

    @Test
    void rejectsDisguisedAudioInvalidOffsetsAndTruncatedOrOversizedFiles() {
        byte[] movie = movie("isom", "vide", "avc1", 28);
        assertThat(VideoFiles.supported(file("fake.mp4", box("ftyp", ascii("isom0000"))))).isFalse();
        assertThat(VideoFiles.supported(file("sound.mp4", movie("isom", "soun", "mp4a", 28)))).isFalse();
        assertThat(VideoFiles.supported(file("sound.mp4", movie("isom", "vide", "mp4a", 28)))).isFalse();
        assertThat(VideoFiles.supported(file("invalid.mp4", movie("isom", "vide", "avc1", 31)))).isFalse();
        assertThat(VideoFiles.supported(file("invalid.jpg", movie))).isFalse();
        assertThat(VideoFiles.supported(new MockMultipartFile("file", "big.mov", null, movie) {
            @Override public long getSize() { return 100L * 1024 * 1024 + 1; }
        })).isFalse();
        var truncated = file("bad.mp4", Arrays.copyOf(movie, movie.length - 1));
        assertThatThrownBy(() -> VideoFiles.clean(truncated)).isInstanceOf(IOException.class);
    }

    private static MockMultipartFile file(String name, byte[] bytes) {
        return new MockMultipartFile("file", name, "video/mp4", bytes) {
            @Override public byte[] getBytes() { throw new AssertionError("Must stream the movie"); }
        };
    }

    private static byte[] movie(String brand, String handler, String format, int offset) {
        byte[] header = box("hdlr", new byte[8], ascii(handler), new byte[12]);
        byte[] visual = ByteBuffer.allocate(78).putShort(24, (short) 640).putShort(26, (short) 480).array();
        byte[] table = box("stbl",
                box("stsd", ints(0, 1), box(format, visual)),
                box("stsz", ints(0, 0, 1, 4)),
                box("stco", ints(0, 1, offset)));
        byte[] track = box("trak", box("mdia", header, box("minf", table)), box("udta", ascii("location")));
        return join(
                box("ftyp", ascii(brand), ints(0), ascii(brand)), box("mdat", new byte[]{1, 2, 3, 4}),
                box("moov", track, box("meta", ascii("author"))), box("uuid", new byte[16], ascii("device")));
    }

    private static byte[] box(String name, byte[]... parts) {
        byte[] data = join(parts);
        return join(ints(data.length + 8), ascii(name), data);
    }

    private static byte[] join(byte[]... items) {
        var bytes = new ByteArrayOutputStream();
        for (byte[] item : items) bytes.writeBytes(item);
        return bytes.toByteArray();
    }

    private static byte[] ints(int... values) {
        var buffer = ByteBuffer.allocate(values.length * 4);
        for (int value : values) buffer.putInt(value);
        return buffer.array();
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }
}
