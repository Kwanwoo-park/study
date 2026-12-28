package spring.study.common.component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Inspect the encoded image before any of the uploads in a batch are written. */
public final class ImageFiles {
    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif");
    private static final int MAX_FILES = 10;

    static final long MAX_BYTES = 20L * 1024 * 1024;
    private static final long MAX_PIXELS = 48_000_000L;
    private static final long MAX_ANIMATED_PIXELS = 100_000_000L;
    private static final int MAX_FRAMES = 300;

    private ImageFiles() {}

    public enum Check { OK, EMPTY, TOO_MANY, UNSUPPORTED }

    public static boolean supported(MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) return false;
        String ext = StringUtils.getFilenameExtension(file.getOriginalFilename());
        return ext != null && EXTENSIONS.contains(ext.toLowerCase(Locale.ROOT)) && isPhoto(file);
    }

    public static Check check(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) return Check.EMPTY;
        if (files.size() > MAX_FILES) return Check.TOO_MANY;
        if (!files.stream().allMatch(ImageFiles::supported)) return Check.UNSUPPORTED;
        return Check.OK;
    }

    public static Check checkPhotos(List<MultipartFile> files) {
        if (files == null || files.stream().anyMatch(file -> file == null || file.isEmpty())) return Check.EMPTY;
        return check(files);
    }

    private static boolean isPhoto(MultipartFile file) {
        try (InputStream bytes = file.getInputStream();
             MemoryCacheImageInputStream stream = new MemoryCacheImageInputStream(bytes)) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            try {
                String extension = StringUtils.getFilenameExtension(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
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
        } catch (IOException | RuntimeException invalidPhoto) {
            return false;
        }
    }
}
