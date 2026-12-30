package spring.study.common.component;

import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

/** Bounded inspection of self-contained MP4 and QuickTime files, without decoding the movie. */
public final class VideoFiles {
    private static final int MAX_BOXES = 8192;
    private static final Set<String> BRANDS = Set.of("isom", "iso2", "iso3", "iso4", "iso5", "iso6",
            "iso7", "iso8", "iso9", "mp41", "mp42", "M4V ", "avc1", "hvc1", "hev1", "MSNV", "qt  ");
    private static final Set<String> VIDEO_FORMATS = Set.of("avc1", "avc2", "avc3", "avc4", "hvc1", "hev1",
            "dvh1", "dvhe", "dvav", "dva1", "mp4v", "av01", "vp08", "vp09", "s263", "jpeg", "mjpa", "mjpb",
            "apch", "apcn", "apcs", "apco", "ap4h", "ap4x");
    private static final Set<String> METADATA = Set.of("udta", "meta", "uuid", "XMP_", "loci", "free", "skip");

    private VideoFiles() {}

    public static boolean supported(MultipartFile file) {
        try {
            inspect(file);
            return true;
        } catch (IOException | RuntimeException invalid) {
            return false;
        }
    }

    /** Caller closes the stream. Its content length is unchanged, including for 64-bit box headers. */
    public static InputStream clean(MultipartFile file) throws IOException {
        List<Box> metadata = inspect(file);
        return new CleanStream(file.getInputStream(), metadata);
    }

    private static List<Box> inspect(MultipartFile file) throws IOException {
        if (file == null || file.getSize() <= 0 || file.getSize() > ImageFiles.MAX_BYTES) throw invalid();
        String extension = StringUtils.getFilenameExtension(file.getOriginalFilename());
        if (!"mp4".equalsIgnoreCase(extension) && !"mov".equalsIgnoreCase(extension)) throw invalid();
        try (var in = new DataInputStream(new BufferedInputStream(file.getInputStream()))) {
            Inspector movie = new Inspector(in);
            movie.boxes("file", (int) file.getSize(), null);
            if (in.read() != -1 || movie.tracks.stream().noneMatch(track -> track.hasVideo(movie.media))) throw invalid();
            return movie.metadata;
        }
    }

    private static IOException invalid() {
        return new IOException("읽을 수 있는 MP4 또는 MOV 동영상을 첨부해 주세요.");
    }

    private record Box(String type, int start, int body, int end) {}

    private static final class Track {
        boolean video;
        boolean visualEntry;
        long firstChunk = -1;
        long firstSampleSize;

        boolean hasVideo(List<Box> media) {
            return video && visualEntry && firstSampleSize > 0 && media.stream()
                    .anyMatch(box -> firstChunk >= box.body && firstChunk <= box.end - firstSampleSize);
        }
    }

    private static final class Inspector {
        private final DataInputStream input;
        private final List<Box> media = new ArrayList<>();
        private final List<Box> metadata = new ArrayList<>();
        private final List<Track> tracks = new ArrayList<>();
        private int position;
        private int boxCount;
        private boolean movieFound;

        Inspector(DataInputStream input) {
            this.input = input;
        }

        // Only descend along the fixed movie/track/media/sample-table hierarchy.
        void boxes(String parent, int end, Track track) throws IOException {
            while (position < end) {
                Box box = header(end);
                if (box.start == 0 && !box.type.equals("ftyp")) throw invalid();
                if (METADATA.contains(box.type) || box.type.startsWith("©")) {
                    metadata.add(box);
                } else {
                    switch (parent + "/" + box.type) {
                        case "file/ftyp" -> {
                            if (box.start != 0 || box.end - position < 8 || (box.end - position) % 4 != 0
                                    || !BRANDS.contains(tag())) throw invalid();
                        }
                        case "file/mdat" -> media.add(box);
                        case "file/moov" -> {
                            if (movieFound) throw invalid();
                            movieFound = true;
                            boxes(box.type, box.end, null);
                        }
                        case "file/moof", "moov/mvex" -> throw invalid();
                        case "moov/trak" -> {
                            if (tracks.size() >= 64) throw invalid();
                            Track next = new Track();
                            tracks.add(next);
                            boxes(box.type, box.end, next);
                        }
                        case "trak/mdia", "mdia/minf", "minf/stbl" -> boxes(box.type, box.end, track);
                        case "mdia/hdlr" -> {
                            if (box.end - position < 24) throw invalid();
                            skipTo(position + 8);
                            track.video = tag().equals("vide");
                        }
                        case "stbl/stsd" -> descriptions(box.end, track);
                        case "stbl/stsz" -> sampleSizes(box.end, track);
                        case "stbl/stco", "stbl/co64" -> offsets(box, track);
                    }
                }
                skipTo(box.end);
            }
        }

        private void descriptions(int end, Track track) throws IOException {
            if (end - position < 8 || number() != 0) throw invalid();
            long entries = number();
            for (int i = 0; i < entries; i++) {
                Box entry = header(end);
                if (VIDEO_FORMATS.contains(entry.type)) {
                    if (entry.end - position < 78) throw invalid();
                    skipTo(position + 24);
                    long dimensions = number();
                    if (dimensions >>> 16 == 0 || (dimensions & 0xffff) == 0) throw invalid();
                    track.visualEntry = true;
                }
                skipTo(entry.end);
            }
            if (position != end) throw invalid();
        }

        private void sampleSizes(int end, Track track) throws IOException {
            if (end - position < 12 || number() != 0) throw invalid();
            long constant = number();
            long samples = number();
            if (end - position != (constant == 0 ? samples * 4 : 0)) throw invalid();
            if (samples > 0) track.firstSampleSize = constant == 0 ? number() : constant;
        }

        private void offsets(Box box, Track track) throws IOException {
            if (box.end - position < 8 || number() != 0) throw invalid();
            long count = number();
            int width = box.type.equals("co64") ? 8 : 4;
            if (box.end - position != count * width) throw invalid();
            if (count > 0) track.firstChunk = width == 4 ? number() : (number() << 32) | number();
        }

        private Box header(int end) throws IOException {
            if (++boxCount > MAX_BOXES || end - position < 8) throw invalid();
            int start = position;
            long size = number();
            String name = tag();
            if (size == 1) {
                if (end - position < 8 || number() != 0) throw invalid();
                size = number();
            } else if (size == 0 && name.equals("mdat")) {
                size = end - start;
            }
            if (size < position - start || size > end - start) throw invalid();
            return new Box(name, start, position, start + (int) size);
        }

        private long number() throws IOException {
            position += 4;
            return Integer.toUnsignedLong(input.readInt());
        }

        private String tag() throws IOException {
            byte[] bytes = new byte[4];
            input.readFully(bytes);
            position += 4;
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }

        private void skipTo(int end) throws IOException {
            if (end < position) throw invalid();
            if (end > position) {
                // A file stream can seek past EOF. Confirm that the final byte actually exists.
                input.skipNBytes(end - position - 1L);
                input.readUnsignedByte();
                position = end;
            }
        }
    }

    /** Replace user metadata with zero-filled free boxes, keeping every media offset valid. */
    private static final class CleanStream extends InputStream {
        private final InputStream input;
        private final List<Box> metadata;
        private final byte[] single = new byte[1];
        private int index;
        private int position;

        CleanStream(InputStream input, List<Box> metadata) {
            this.input = input;
            this.metadata = metadata;
        }

        @Override public int read() throws IOException {
            return read(single, 0, 1) == -1 ? -1 : Byte.toUnsignedInt(single[0]);
        }

        @Override public int read(byte[] buffer, int offset, int length) throws IOException {
            int count = input.read(buffer, offset, length);
            if (count <= 0) return count;
            while (index < metadata.size()) {
                Box box = metadata.get(index);
                if (box.start >= position + count) break;
                int start = Math.max(position, box.start);
                int end = Math.min(position + count, box.end);
                int target = offset + (start - position);
                Arrays.fill(buffer, target, target + end - start, (byte) 0);
                if (start < box.start + 8) {
                    byte[] header = ByteBuffer.allocate(8).putInt(box.end - box.start).putInt(0x66726565).array();
                    System.arraycopy(header, start - box.start, buffer, target, Math.min(end, box.start + 8) - start);
                }
                if (end < box.end) break;
                index++;
            }
            position += count;
            return count;
        }

        @Override public void close() throws IOException {
            input.close();
        }
    }
}
