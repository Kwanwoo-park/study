package spring.study.recommendation.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.recommendation.component.VideoEditor;
import spring.study.recommendation.component.YouTubeDurations;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.service.RecommendationService;

import java.util.ArrayList;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RecommendationViewFacade {
    private static final String REDIRECT = "redirect:/admin/recommendation?";
    private static final String MISSING = "이미 내려간 영상입니다. 다른 영상을 선택해 주세요.";
    private final RecommendationService recommendations;
    private final Optional<YouTubeDurations> youtube;
    private final VideoEditor editor;

    private Page<VideoItem> withDurations(Page<VideoItem> page) {
        return youtube.map(lookup -> lookup.fill(page)).orElse(page);
    }

    public String watch(Integer id, int page, Model model, long memberId, boolean saved) {
        Page<VideoItem> videos = withDurations(saved ? recommendations.saved(memberId, page) : recommendations.list(page));
        model.addAttribute("savedOnly", saved);
        model.addAttribute("videos", videos);
        VideoItem selected = null;
        if (id != null) {
            selected = saved ? recommendations.findSaved(memberId, id).orElse(null)
                    : videos.stream().filter(item -> id.equals(item.id())).findFirst()
                            .or(() -> recommendations.find(id)).orElse(null);
            if (selected == null || selected.link() == null) {
                model.addAttribute("error", saved ? "나중에 보기 목록에 없는 영상이에요." : MISSING);
            }
        } else if (!saved && videos.getTotalElements() == 1) {
            selected = videos.getContent().get(0);
        }
        if (selected != null && selected.link() != null) model.addAttribute("selected", selected);
        ArrayList<Integer> ids = new ArrayList<>(videos.stream().map(VideoItem::id).toList());
        if (selected != null) ids.add(selected.id());
        model.addAttribute("savedIds", recommendations.savedIds(memberId, ids));
        return "recommendation/watch";
    }

    public String settings(Integer edit, int page, Model model) {
        VideoForm draft = new VideoForm(null, "", "", "", "", "");
        if (edit != null) {
            Optional<VideoItem> item = recommendations.find(edit);
            if (item.isEmpty()) model.addAttribute("error", MISSING);
            else draft = VideoForm.from(item.get());
        }
        return editPage(draft, page, model);
    }

    public String update(VideoForm draft, boolean preview, int page, Model model) {
        VideoEditor.Result result = editor.update(draft, preview);
        if (result == VideoEditor.Status.SAVED) {
            return draft.id() == null ? REDIRECT + "saved" : REDIRECT + "updated&page=" + page;
        }
        if (result == VideoEditor.Status.MISSING) return REDIRECT + "missing";
        if (result instanceof VideoEditor.Invalid invalid) model.addAttribute("error", invalid.message());
        if (result instanceof VideoEditor.Preview ready) model.addAttribute("preview", ready.item());
        return editPage(draft, page, model);
    }

    public String remove(Integer id, int page) {
        if (id == null || !recommendations.remove(id)) return REDIRECT + "missing";
        return REDIRECT + "removed&page=" + page;
    }

    private String editPage(VideoForm draft, int page, Model model) {
        model.addAttribute("draft", draft);
        model.addAttribute("urlLimit", RecommendedVideo.URL_LIMIT);
        model.addAttribute("titleLimit", RecommendedVideo.TITLE_LIMIT);
        model.addAttribute("videos", withDurations(recommendations.list(page)));
        return "admin/recommendation";
    }
}
