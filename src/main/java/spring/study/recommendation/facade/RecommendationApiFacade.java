package spring.study.recommendation.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.common.component.BusinessResponse;
import spring.study.common.web.ApiResponses;
import spring.study.recommendation.component.VideoEditor;
import spring.study.recommendation.dto.VideoForm;
import spring.study.recommendation.dto.VideoItem;
import spring.study.recommendation.service.RecommendationService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class RecommendationApiFacade {
    private final RecommendationService recommendations;
    private final VideoEditor editor;

    public record Catalog(List<VideoItem> items, int page, int pages, VideoItem selected, List<Integer> savedIds,
                          String csrf) {}

    public ResponseEntity<ApiResponses.Payload<Catalog>> catalog(long member, int page, Integer id, boolean saved, String csrf) {
        Page<VideoItem> list = saved ? recommendations.saved(member, page) : recommendations.list(page);
        VideoItem item = id == null
                ? null : (saved ? recommendations.findSaved(member, id) : recommendations.find(id)).orElse(null);
        ArrayList<Integer> ids = new ArrayList<>(list.stream().map(VideoItem::id).toList());
        if (item != null && !ids.contains(id)) ids.add(id);
        return ApiResponses.object(new Catalog(list.getContent(), list.getNumber(), list.getTotalPages(), item,
                recommendations.savedIds(member, ids), csrf));
    }

    public ResponseEntity<ApiResponses.Payload<Catalog>> adminCatalog(int page, String csrf) {
        Page<VideoItem> list = recommendations.list(page);
        return ApiResponses.object(new Catalog(list.getContent(), list.getNumber(), list.getTotalPages(), null, List.of(), csrf));
    }

    public ResponseEntity<?> save(VideoForm draft) {
        return edit(draft, false);
    }

    public ResponseEntity<?> preview(VideoForm draft) {
        return edit(draft, true);
    }

    private ResponseEntity<?> edit(VideoForm draft, boolean preview) {
        VideoEditor.Result result = editor.update(draft, preview);
        if (result instanceof VideoEditor.Invalid invalid) {
            return ApiResponses.badRequest(Map.of("message", invalid.message()));
        }
        if (result instanceof VideoEditor.Preview item) return ApiResponses.object(item.item());
        if (result == VideoEditor.Status.MISSING) return ResponseEntity.notFound().build();
        return ResponseEntity.noContent().build();
    }

    public ResponseEntity<Void> remove(int id) {
        return recommendations.remove(id) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    public ResponseEntity<Long> recordView(int id, long memberId) {
        return recommendations.recordView(id, memberId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    public ResponseEntity<Void> setSaved(long memberId, int id, boolean saved) {
        if (!recommendations.setSaved(memberId, id, saved)) {
            return BusinessResponse.VIDEO_MISSING.expected(ResponseEntity.notFound().build());
        }
        return ResponseEntity.noContent().build();
    }
}
