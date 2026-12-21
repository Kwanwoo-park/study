package spring.study.common.component;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** The stricter photo check is opt-in. Other upload endpoints only require an allowed extension. */
public final class ImageFiles {
    private static final Set<String> EXTENSIONS = Set.of("jpg", "jpeg", "png", "gif");
    private static final int MAX_FILES = 10;

    private ImageFiles() {}

    public enum Check { OK, EMPTY, TOO_MANY, UNSUPPORTED }

    public static boolean supported(MultipartFile file) {
        if (file == null) return false;
        String ext = StringUtils.getFilenameExtension(file.getOriginalFilename());
        return ext != null && EXTENSIONS.contains(ext.toLowerCase(Locale.ROOT));
    }

    public static Check check(List<MultipartFile> files) {
        if (files == null || files.isEmpty()) return Check.EMPTY;
        if (files.size() > MAX_FILES) return Check.TOO_MANY;
        if (!files.stream().allMatch(ImageFiles::supported)) return Check.UNSUPPORTED;
        return Check.OK;
    }

    public static Check checkPhotos(List<MultipartFile> files) {
        if (files == null || files.stream().anyMatch(file -> file == null || file.isEmpty())) return Check.EMPTY;
        Check result = check(files);
        if (result != Check.OK) return result;
        return files.stream().allMatch(ImageFiles::isPhoto) ? Check.OK : Check.UNSUPPORTED;
    }

    private static boolean isPhoto(MultipartFile file) {
        try (InputStream bytes = file.getInputStream(); var stream = new MemoryCacheImageInputStream(bytes)) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) return false;
            ImageReader reader = readers.next();
            try {
                String extension = StringUtils.getFilenameExtension(file.getOriginalFilename()).toLowerCase(Locale.ROOT);
                String format = reader.getFormatName().toLowerCase(Locale.ROOT);
                if (extension.equals("jpg")) extension = "jpeg";
                if (!format.equals(extension)) return false;
                reader.setInput(stream, true, true);
                return reader.getWidth(0) > 0 && reader.getHeight(0) > 0;
            } finally {
                reader.dispose();
            }
        } catch (IOException invalidPhoto) {
            return false;
        }
    }
}
