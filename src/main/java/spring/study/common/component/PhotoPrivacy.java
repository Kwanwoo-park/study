package spring.study.common.component;

import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

/** Copy compressed image data without re-encoding pixels or allocating full-resolution frames. */
public final class PhotoPrivacy {
    private static final Set<String> PNG = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA",
            "sRGB", "cHRM", "bKGD", "sBIT", "acTL", "fcTL", "fdAT", "cICP");
    private static final byte[] SIGNATURE = {(byte)137,80,78,71,13,10,26,10};
    private static final int BUFFER_SIZE = 64 * 1024;

    private final byte[] buffer = new byte[BUFFER_SIZE];
    private final DataInputStream in;
    private final DataOutputStream out;

    private PhotoPrivacy(DataInputStream in, OutputStream output) {
        this.in = in;
        this.out = new DataOutputStream(output);
    }

    public static byte[] clean(MultipartFile file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        write(file, out);
        return out.toByteArray();
    }

    @FunctionalInterface
    public interface FileAction<T> {
        T apply(Path path) throws IOException;
    }

    /** The clean file is available only for the duration of the read or upload. */
    public static <T> T withCleanFile(MultipartFile file, FileAction<T> action) throws IOException {
        Path staged = Files.createTempFile("upload-photo-", ".tmp");
        try {
            try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(staged))) {
                write(file, output);
            }
            return action.apply(staged);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** The caller owns the output stream and must discard partial output on failure. */
    public static void write(MultipartFile file, OutputStream output) throws IOException {
        if (file.getSize() < 13 || file.getSize() > ImageFiles.MAX_BYTES) throw invalid();
        try (var input = new DataInputStream(new BufferedInputStream(file.getInputStream(), BUFFER_SIZE))) {
            new PhotoPrivacy(input, output).copyImage();
        } catch (EOFException malformed) {
            throw invalid();
        }
    }

    private void copyImage() throws IOException {
        in.mark(13);
        in.readFully(buffer, 0, 13);
        in.reset();
        if (u(0) == 255 && u(1) == 216) jpeg();
        else if (Arrays.equals(buffer, 0, 8, SIGNATURE, 0, 8)) png();
        else if (ascii(0, 6).matches("GIF8[79]a")) gif();
        else throw invalid();
    }

    private void copy(int count) throws IOException {
        while (count > 0) {
            int size = Math.min(count, buffer.length);
            in.readFully(buffer, 0, size);
            out.write(buffer, 0, size);
            count -= size;
        }
    }

    private void jpeg() throws IOException {
        copy(2);
        boolean scan = false;
        while (true) {
            if (!scan && in.readUnsignedByte() != 255) throw invalid();
            int marker = scan ? copyScan() : in.readUnsignedByte();
            while (marker == 255) marker = in.readUnsignedByte();
            if (marker == 217) {
                out.writeShort(0xffd9);
                return;
            }
            int size = in.readUnsignedShort() - 2;
            if (size < 0) throw invalid();
            if (marker == 225 && size >= 6) {
                in.readFully(buffer, 0, 6);
                if (ascii(0, 6).equals("Exif\0\0")) {
                    byte[] safe = orientation(size - 6);
                    if (safe != null) {
                        out.writeShort(0xffe1);
                        out.writeShort(safe.length + 8);
                        out.writeBytes("Exif\0\0");
                        out.write(safe);
                    }
                } else in.skipNBytes(size - 6);
            } else if (marker == 238 && size == 12) {
                in.readFully(buffer, 0, size);
                if (ascii(0, 5).equals("Adobe")) {
                    out.writeShort(0xffee);
                    out.writeShort(14);
                    out.write(buffer, 0, size);
                }
            } else if (marker < 224 && marker != 216) {
                out.writeShort(0xff00 | marker);
                out.writeShort(size + 2);
                copy(size);
            } else in.skipNBytes(size);
            scan = marker == 218;
        }
    }

    // Stop at each marker, including those between scans in a progressive JPEG.
    // FF 00 and restart markers belong to the compressed data, even across buffers.
    private int copyScan() throws IOException {
        while (true) {
            in.mark(buffer.length);
            int size = in.read(buffer);
            if (size < 0) throw invalid();
            int p = 0;
            while (p < size) {
                if (u(p) != 255) p++;
                else if (p + 1 < size && scanByte(u(p + 1))) p += 2;
                else break;
            }
            out.write(buffer, 0, p);
            if (p == size) continue;
            in.reset();
            in.skipNBytes(p + 1);
            int marker = in.readUnsignedByte();
            if (!scanByte(marker)) return marker;
            out.writeShort(0xff00 | marker);
        }
    }

    private static boolean scanByte(int value) {
        return value == 0 || value >= 208 && value <= 215;
    }

    // Rebuild only the TIFF orientation tag. No thumbnails, pointers, device IDs, XMP or GPS survive.
    private byte[] orientation(int length) throws IOException {
        if (length < 10) {
            in.skipNBytes(length);
            return null;
        }
        ByteBuffer t = ByteBuffer.wrap(buffer);
        in.readFully(buffer, 0, 8);
        if (t.getShort(0) == 0x4949) t.order(ByteOrder.LITTLE_ENDIAN);
        int offset = t.getInt(4);
        if ((t.getShort(0) != 0x4949 && t.getShort(0) != 0x4d4d) || t.getShort(2) != 42
                || offset < 8 || offset > length - 2) {
            in.skipNBytes(length - 8);
            return null;
        }
        in.skipNBytes(offset - 8);
        in.readFully(buffer, 0, 2);
        int count = Short.toUnsignedInt(t.getShort(0));
        int remaining = length - offset - 2;
        short rotation = 0;
        for (int i = 0; i < count && remaining >= 12; i++) {
            in.readFully(buffer, 0, 12);
            remaining -= 12;
            if (t.getShort(0) == 274 && t.getShort(2) == 3 && t.getInt(4) == 1) {
                rotation = t.getShort(8);
                break;
            }
        }
        in.skipNBytes(remaining);
        if (rotation < 2 || rotation > 8) return null;
        return ByteBuffer.allocate(26).putShort((short)0x4d4d).putShort((short)42).putInt(8)
                .putShort((short)1).putShort((short)274).putShort((short)3).putInt(1)
                .putShort(rotation).putShort((short)0).putInt(0).array();
    }

    private void png() throws IOException {
        copy(8);
        boolean imageData = false;
        while (true) {
            int size = in.readInt();
            if (size < 0 || size > ImageFiles.MAX_BYTES) throw invalid();
            in.readFully(buffer, 0, 4);
            String type = ascii(0, 4);
            if (PNG.contains(type)) {
                // ImageIO may allocate the declared chunk length before checking the palette.
                // PLTE (256 RGB entries) is the largest retained non-pixel chunk.
                if (type.equals("IDAT")) imageData = true;
                else if (type.equals("fdAT")) {
                    if (!imageData) throw invalid();
                } else if (size > 256 * 3) throw invalid();
                out.writeInt(size);
                out.write(buffer, 0, 4);
                copy(size + 4); // Include the original CRC.
            } else if (type.equals("eXIf")) {
                byte[] safe = orientation(size);
                in.skipNBytes(4);
                if (safe != null) {
                    CRC32 crc = new CRC32();
                    crc.update(type.getBytes(StandardCharsets.US_ASCII));
                    crc.update(safe);
                    out.writeInt(safe.length);
                    out.writeBytes(type);
                    out.write(safe);
                    out.writeInt((int) crc.getValue());
                }
            } else in.skipNBytes(size + 4);
            if (type.equals("IEND")) return;
        }
    }

    private void gif() throws IOException {
        copy(13);
        copy(palette(u(10)));
        while (true) {
            int block = in.readUnsignedByte();
            if (block == 59) {
                out.write(block);
                return;
            }
            boolean keep;
            if (block == 44) {
                out.write(block);
                copy(9);
                copy(palette(u(8)) + 1); // Local palette and minimum LZW code size.
                keep = true;
            } else if (block == 33) {
                int type = in.readUnsignedByte();
                keep = gifControl(type);
                if (keep) out.writeShort(0x2100 | type);
            } else throw invalid();
            int size;
            do {
                size = in.readUnsignedByte();
                if (keep) {
                    out.write(size);
                    copy(size);
                } else in.skipNBytes(size);
            } while (size != 0);
        }
    }

    private boolean gifControl(int type) throws IOException {
        if (type != 249 && type != 255) return false;
        int length = type == 249 ? 6 : 17;
        in.mark(length);
        int read = in.readNBytes(buffer, 0, length);
        in.reset();
        if (read != length) return false;
        if (type == 249) return u(0) == 4 && u(5) == 0;
        return u(0) == 11 && Set.of("NETSCAPE2.0", "ANIMEXTS1.0").contains(ascii(1, 11))
                && u(12) == 3 && u(13) == 1 && u(16) == 0;
    }

    private static int palette(int flags) { return (flags & 128) == 0 ? 0 : 6 << (flags & 7); }
    private int u(int index) { return Byte.toUnsignedInt(buffer[index]); }
    private String ascii(int offset, int size) {
        return new String(buffer, offset, size, StandardCharsets.US_ASCII);
    }
    private static IOException invalid() { return new IOException("이미지 메타데이터를 처리할 수 없습니다."); }
}
