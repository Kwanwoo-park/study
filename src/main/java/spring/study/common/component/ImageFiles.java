package spring.study.common.component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Inspect the encoded image before any of the uploads in a batch are written. */
public final class ImageFiles {
    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif");
    private static final int MAX_FILES = 10;

    public static final long MAX_BYTES = 100L * 1024 * 1024;
    public static final long MEMORY_LIMIT = 4L * 1024 * 1024;
    private static final long MAX_PIXELS = 48_000_000L;
    private static final long MAX_ANIMATED_PIXELS = 100_000_000L;
    private static final int MAX_FRAMES = 300;

    private ImageFiles() {}

    public enum Check { OK, EMPTY, TOO_MANY, UNSUPPORTED }

    public static boolean supported(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) return false;
        String ext = StringUtils.getFilenameExtension(file.getOriginalFilename());
        if (ext == null) return false;
        ext = ext.toLowerCase(Locale.ROOT);
        return EXTENSIONS.contains(ext) && isPhoto(file, ext);
    }

    public static Check check(List<MultipartFile> files) {
        return checkBatch(files, false);
    }

    public static Check checkPost(List<MultipartFile> files) {
        return checkBatch(files, true);
    }

    private static Check checkBatch(List<MultipartFile> files, boolean post) {
        if (files == null || files.isEmpty()) return Check.EMPTY;
        if (files.size() > MAX_FILES) return Check.TOO_MANY;
        for (MultipartFile file : files) {
            if (file == null || file.isEmpty()) return post ? Check.EMPTY : Check.UNSUPPORTED;
            boolean accepted = post && isVideo(file) ? VideoFiles.supported(file) : supported(file);
            if (!accepted) return Check.UNSUPPORTED;
        }
        return Check.OK;
    }

    public static boolean isVideo(MultipartFile file) {
        String ext = StringUtils.getFilenameExtension(file.getOriginalFilename());
        return "mp4".equalsIgnoreCase(ext) || "mov".equalsIgnoreCase(ext);
    }

    private static boolean isPhoto(MultipartFile file, String extension) {
        // Decode the bytes that will actually be served. Some ImageIO readers still
        // assemble entire metadata blocks even when ignoreMetadata is set.
        try {
            if (file.getSize() > MEMORY_LIMIT) {
                return PhotoPrivacy.withCleanFile(file, path -> {
                    try (var stream = new FileImageInputStream(path.toFile())) {
                        return decodable(stream, extension);
                    }
                });
            }
            byte[] clean = PhotoPrivacy.clean(file);
            try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(clean))) {
                return decodable(stream, extension);
            }
        } catch (IOException | RuntimeException invalidPhoto) {
            return false;
        }
    }

    private static boolean decodable(ImageInputStream stream, String extension) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
        if (!readers.hasNext()) return false;
        ImageReader reader = readers.next();
        try {
            String format = reader.getFormatName().toLowerCase(Locale.ROOT);
            if (extension.equals("jpg")) extension = "jpeg";
            if (!format.equals(extension)) return false;
            reader.setInput(stream, false, true);
            long pixels = 0;
            for (int frame = 0; frame <= MAX_FRAMES; frame++) {
                int width;
                try {
                    width = reader.getWidth(frame);
                } catch (IndexOutOfBoundsException end) {
                    return frame > 0;
                }
                int height = reader.getHeight(frame);
                long area = (long) width * height;
                pixels += area;
                if (frame == MAX_FRAMES || width < 1 || height < 1 || width > 16384 || height > 16384
                        || area > MAX_PIXELS || pixels > MAX_ANIMATED_PIXELS) return false;
                // Bound the decoded buffer while checking that a frame can actually be read.
                ImageReadParam params = reader.getDefaultReadParam();
                int step = Math.max(width, height) / 1024 + 1;
                params.setSourceSubsampling(step, step, 0, 0);
                reader.read(frame, params).flush();
                if (!format.equals("gif")) return true;
            }
            return false;
        } finally {
            reader.dispose();
        }
    }
}
