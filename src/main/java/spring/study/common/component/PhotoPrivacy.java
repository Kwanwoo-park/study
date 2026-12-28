package spring.study.common.component;

import org.springframework.web.multipart.MultipartFile;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Set;
import java.util.zip.CRC32;

/** Copy compressed image data without re-encoding pixels or allocating full-resolution frames. */
public final class PhotoPrivacy {
    private PhotoPrivacy() {}
    private static final Set<String> PNG = Set.of("IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA",
            "sRGB", "cHRM", "bKGD", "sBIT", "acTL", "fcTL", "fdAT", "cICP");
    private static final byte[] SIGNATURE = {(byte)137,80,78,71,13,10,26,10};

    public static byte[] clean(MultipartFile file) throws IOException {
        if (file.getSize() > ImageFiles.MAX_BYTES) throw invalid();
        byte[] data = file.getBytes();
        if (data.length < 13 || data.length > ImageFiles.MAX_BYTES) throw invalid();
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        try {
            if (u(data,0)==255 && u(data,1)==216) jpeg(data, out);
            else if (Arrays.equals(data,0,8,SIGNATURE,0,8)) png(data, out);
            else if (ascii(data,0,6).matches("GIF8[79]a")) gif(data, out);
            else throw invalid();
        } catch (IndexOutOfBoundsException | IllegalArgumentException malformed) {
            throw invalid();
        }
        return out.toByteArray();
    }

    private static void jpeg(byte[] b, ByteArrayOutputStream out) throws IOException {
        out.write(b,0,2);
        int p = 2;
        boolean scan = false;
        while (p < b.length) {
            if (scan) {
                int start = p;
                while (p < b.length) {
                    if (u(b,p) != 255) { p++; continue; }
                    int next = u(b,p+1);
                    if (next != 0 && (next < 208 || next > 215)) break;
                    p += 2;
                }
                out.write(b,start,p-start);
                scan = false;
            }
            if (u(b,p++) != 255) throw invalid();
            while (u(b,p)==255) p++;
            int marker = u(b,p++);
            if (marker==217) { out.write(255); out.write(217); return; }
            int length = u(b,p)*256 + u(b,p+1);
            if (length < 2 || length > b.length-p) throw invalid();
            if (marker == 225 && length >= 8 && ascii(b,p+2,6).equals("Exif\0\0")) {
                byte[] safe = orientation(b,p+8,length-8);
                if (safe != null) {
                    out.writeBytes(new byte[]{-1,-31,0,(byte)(safe.length+8),69,120,105,102,0,0});
                    out.writeBytes(safe);
                }
            } else if (marker == 238 && length == 14 && ascii(b,p+2,5).equals("Adobe")
                    || marker < 224 && marker != 216) {
                out.write(255);
                out.write(marker);
                out.write(b,p,length);
            }
            p += length;
            scan = marker == 218;
        }
        throw invalid();
    }

    // Rebuild only the TIFF orientation tag. No thumbnails, pointers, device IDs, XMP or GPS survive.
    private static byte[] orientation(byte[] b, int start, int length) {
        if (length < 10) return null;
        ByteBuffer t = ByteBuffer.wrap(b,start,length).slice();
        if (t.getShort(0) == 0x4949) t.order(ByteOrder.LITTLE_ENDIAN);
        else if (t.getShort(0) != 0x4d4d) return null;
        if (t.getShort(2) != 42) return null;
        int offset = t.getInt(4);
        if (offset < 8 || offset > length-2) return null;
        int count = Short.toUnsignedInt(t.getShort(offset));
        int p = offset+2;
        for (int i=0; i<count && p<=length-12; i++,p+=12) {
            if (t.getShort(p)!=274 || t.getShort(p+2)!=3 || t.getInt(p+4)!=1) continue;
            short rotation = t.getShort(p+8);
            if (rotation < 2 || rotation > 8) return null;
            return ByteBuffer.allocate(26).putShort((short)0x4d4d).putShort((short)42).putInt(8)
                    .putShort((short)1).putShort((short)274).putShort((short)3).putInt(1)
                    .putShort(rotation).putShort((short)0).putInt(0).array();
        }
        return null;
    }

    private static void png(byte[] b, ByteArrayOutputStream out) throws IOException {
        out.writeBytes(SIGNATURE);
        ByteBuffer data = ByteBuffer.wrap(b);
        for (int p=8; p<=b.length-12;) {
            int n=data.getInt(p);
            if (n<0 || n>b.length-p-12) throw invalid();
            String type=ascii(b,p+4,4);
            if (PNG.contains(type)) out.write(b,p,n+12);
            if (type.equals("eXIf")) {
                byte[] safe=orientation(b,p+8,n);
                if (safe!=null) {
                    CRC32 crc = new CRC32();
                    crc.update(b,p+4,4);
                    crc.update(safe);
                    out.writeBytes(ByteBuffer.allocate(safe.length+12).putInt(safe.length).put(b,p+4,4)
                            .put(safe).putInt((int)crc.getValue()).array());
                }
            }
            if (type.equals("IEND")) return;
            p+=n+12;
        }
        throw invalid();
    }

    private static void gif(byte[] b, ByteArrayOutputStream out) throws IOException {
        int p = 13 + palette(u(b,10));
        out.write(b,0,p);
        while (p < b.length) {
            int start = p, block = u(b,p++);
            if (block == 59) { out.write(block); return; }
            boolean keep;
            if (block == 44) {
                p += 10 + palette(u(b,p+8));
                keep = true;
            } else if (block == 33) {
                int type=u(b,p++);
                boolean loop = type==255 && u(b,p)==11 && Set.of("NETSCAPE2.0","ANIMEXTS1.0").contains(ascii(b,p+1,11));
                keep = type==249 && u(b,p)==4 && u(b,p+5)==0
                        || loop && u(b,p+12)==3 && u(b,p+13)==1 && u(b,p+16)==0;
            } else throw invalid();
            while (u(b,p) != 0) p += u(b,p) + 1;
            p++;
            if (keep) out.write(b,start,p-start);
        }
        throw invalid();
    }

    private static int palette(int flags) { return (flags & 128)==0 ? 0 : 6 << (flags & 7); }
    private static int u(byte[] bytes, int p) { return Byte.toUnsignedInt(bytes[p]); }
    private static String ascii(byte[] bytes, int offset, int size) {
        return new String(bytes, offset, size, StandardCharsets.US_ASCII);
    }
    private static IOException invalid() { return new IOException("이미지 메타데이터를 처리할 수 없습니다."); }
}
