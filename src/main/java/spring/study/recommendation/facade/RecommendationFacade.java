package spring.study.recommendation.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.service.RecommendationService;

@Service
@RequiredArgsConstructor
public class RecommendationFacade {
    private final RecommendationService recommendations;

    public VideoLink current() {
        return recommendations.current().orElse(null);
    }

    public String settings(Model model) {
        VideoLink video = current();
        return editor(model, video, video == null ? "" : video.url(), null);
    }

    public String update(String url, boolean preview, Model model) {
        var video = VideoLink.parse(url);
        if (video.isEmpty()) {
            model.addAttribute("error", "지원하는 HTTPS 영상 주소를 확인해 주세요. 기존 추천은 그대로 유지됩니다.");
            return editor(model, current(), url, null);
        }
        if (preview) return editor(model, current(), url, video.get());

        recommendations.replace(video.get());
        return "redirect:/admin/recommendation?saved";
    }

    public void clear() {
        recommendations.clear();
    }

    private String editor(Model model, VideoLink current, String input, VideoLink preview) {
        model.addAttribute("urlLimit", RecommendedVideo.URL_LIMIT);
        model.addAttribute("input", input);
        model.addAttribute("published", current != null);
        model.addAttribute("preview", preview != null);
        model.addAttribute("video", preview == null ? current : preview);
        return "admin/recommendation";
    }
}
