package spring.study.recommendation.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.recommendation.component.YouTubeDurations;
import spring.study.recommendation.dto.VideoDuration;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.dto.VideoLink;
import spring.study.recommendation.entity.RecommendedVideo;
import spring.study.recommendation.service.RecommendationService;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class RecommendationApiFacade {
    private static final String REDIRECT = "redirect:/admin/recommendation?";
    private static final String MISSING = "이미 내려간 영상입니다. 다른 영상을 선택해 주세요.";
    private final RecommendationService recommendations;
    private final Optional<YouTubeDurations> youtube;

    public record Catalog(List<VideoItem> items, int page, int pages, VideoItem selected, List<Integer> savedIds,
                          String csrf) {}

    public Catalog catalog(long member, int page, Integer id, boolean saved, String csrf) {
        var list = saved ? recommendations.saved(member, page) : recommendations.list(page);
        var item = id == null ? null : (saved ? recommendations.findSaved(member, id) : recommendations.find(id)).orElse(null);
        var ids = new ArrayList<>(list.stream().map(VideoItem::id).toList());
        if (item != null && !ids.contains(id)) ids.add(id);
        return new Catalog(list.getContent(), list.getNumber(), list.getTotalPages(), item,
                recommendations.savedIds(member, ids), csrf);
    }

    public Catalog adminCatalog(int page, String csrf) {
        var list = recommendations.list(page);
        return new Catalog(list.getContent(), list.getNumber(), list.getTotalPages(), null, List.of(), csrf);
    }

    public boolean remove(int id) {
        return recommendations.remove(id);
    }

    private Page<VideoItem> withDurations(Page<VideoItem> page) {
        return youtube.map(lookup -> lookup.fill(page)).orElse(page);
    }

    public Optional<Long> recordView(int id, long memberId) {
        return recommendations.recordView(id, memberId);
    }

    public boolean setSaved(long memberId, int id, boolean saved) {
        return recommendations.setSaved(memberId, id, saved);
    }

    public String watch(Integer id, int page, Model model, long memberId, boolean saved) {
        var videos = withDurations(saved ? recommendations.saved(memberId, page) : recommendations.list(page));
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
        var ids = new java.util.ArrayList<>(videos.stream().map(VideoItem::id).toList());
        if (selected != null) ids.add(selected.id());
        model.addAttribute("savedIds", recommendations.savedIds(memberId, ids));
        return "recommendation/watch";
    }

    public String settings(Integer edit, int page, Model model) {
        var draft = new VideoForm(null, "", "", "", "", "");
        if (edit != null) {
            var item = recommendations.find(edit);
            if (item.isEmpty()) model.addAttribute("error", MISSING);
            else draft = VideoForm.from(item.get());
        }
        return editor(draft, page, model);
    }

    public String update(VideoForm draft, boolean preview, int page, Model model) {
        var link = VideoLink.parse(draft.url());
        String title = clean(draft.title());
        String thumbnail = clean(draft.thumbnail());
        if (link.isEmpty()) {
            model.addAttribute("error", "지원하는 HTTPS 영상 주소를 확인해 주세요. 기존 추천은 그대로 유지됩니다.");
        } else if (title != null && title.length() > RecommendedVideo.TITLE_LIMIT) {
            model.addAttribute("error", "제목은 " + RecommendedVideo.TITLE_LIMIT + "자까지 입력할 수 있습니다.");
        } else if (draft.category() != null && draft.category().strip().length() > 30) {
            model.addAttribute("error", "카테고리는 30자까지 입력할 수 있습니다.");
        } else if (thumbnail != null && VideoLink.imageUrl(thumbnail).isEmpty()) {
            model.addAttribute("error", "썸네일에는 HTTPS 이미지 주소를 입력해 주세요.");
        } else {
            Integer duration;
            try {
                duration = VideoDuration.parse(draft.duration());
            } catch (IllegalArgumentException invalid) {
                model.addAttribute("error", "영상 길이를 0:01 이상으로 입력해 주세요. 예를 들어 3:25 또는 1:02:03처럼 적으면 됩니다.");
                return editor(draft, page, model);
            }
            var item = new VideoItem(draft.id(), title, link.get(), thumbnail, 0, duration, clean(draft.category()));
            if (preview) {
                model.addAttribute("preview", item);
            } else {
                switch (recommendations.save(item)) {
                    case SAVED -> {
                        return draft.id() == null ? REDIRECT + "saved" : REDIRECT + "updated&page=" + page;
                    }
                    case MISSING -> { return REDIRECT + "missing"; }
                    case DUPLICATE -> model.addAttribute("error", "이미 등록한 영상입니다. 목록에서 해당 영상을 수정해 주세요.");
                }
            }
        }
        return editor(draft, page, model);
    }

    public String remove(Integer id, int page) {
        if (id == null || !remove(id)) return REDIRECT + "missing";
        return REDIRECT + "removed&page=" + page;
    }

    private String editor(VideoForm draft, int page, Model model) {
        model.addAttribute("draft", draft);
        model.addAttribute("urlLimit", RecommendedVideo.URL_LIMIT);
        model.addAttribute("titleLimit", RecommendedVideo.TITLE_LIMIT);
        model.addAttribute("videos", withDurations(recommendations.list(page)));
        return "admin/recommendation";
    }

    private static String clean(String input) {
        return input == null || input.isBlank() ? null : input.strip();
    }
}
