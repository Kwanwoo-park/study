package spring.study.common.component;

import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Shared upload limits and extension checks. Individual features still validate the photo content. */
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
}
