package spring.study.studio.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.board.service.BoardService;
import spring.study.member.dto.HubSection;
import spring.study.member.dto.HubSection.Item;
import spring.study.member.dto.SearchScope;
import spring.study.member.entity.Member;
import spring.study.studio.ops.OpsControls;
import spring.study.studio.social.RoomAccess;
import spring.study.studio.video.VideoCatalog;
import spring.study.studio.work.Discovery;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static spring.study.member.dto.HubSection.add;
import static spring.study.common.web.RequestChecks.require;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DiscoveryApiFacade {
    private final Discovery discovery;
    private final BoardService boards;
    private final RoomAccess rooms;
    private final VideoCatalog videos;
    private final OpsControls controls;

    public List<HubSection> load(Member viewer, String query) {
        return load(viewer, query, SearchScope.ALL);
    }

    public List<HubSection> load(Member viewer, String query, SearchScope scope) {
        require(query.length() <= 120, "검색어는 120자까지 입력해 주세요.");
        ArrayList<HubSection> groups = new ArrayList<>();
        Map<String, Boolean> flags = controls.flags();
        String q = query.strip();
        if (!q.isEmpty()) search(groups, viewer, q, scope);
        else if (flags.getOrDefault("groups", true)) groups.addAll(discovery.today(viewer));
        if (flags.getOrDefault("videos", true)) {
            if (q.isEmpty()) addVideos(groups, viewer, q);
            else scope.collect(SearchScope.VIDEO, () -> addVideos(groups, viewer, q));
        }
        return groups;
    }

    private void search(List<HubSection> groups, Member viewer, String q, SearchScope scope) {
        scope.collect(SearchScope.BOARD, () -> add(groups, "게시글·댓글",
                HubSection.boardItems(boards.searchCards(viewer, q, false, null, 0)).stream().limit(8).toList()));
        scope.collect(SearchScope.CHAT, () -> add(groups, "참여 중인 대화", rooms.search(viewer, q).stream()
                .map(hit -> new Item("CHAT", hit.room(), hit.text(), "원문 보기", hit.id())).toList()));
        scope.collect(SearchScope.DIARY, () -> add(groups, "내 일기", discovery.diaries(viewer, q)));
        scope.collect(SearchScope.MEMBER, () -> add(groups, "공개 프로필", discovery.profiles(q)));
    }

    private void addVideos(List<HubSection> groups, Member viewer, String query) {
        boolean home = query.isEmpty();
        List<VideoCatalog.Card> matches = videos.list(viewer, home ? "resume" : "latest", query, "", 0, List.of());
        add(groups, home ? "보던 영상" : "추천 영상", matches.stream().limit(home ? 2 : 8)
                .map(v -> new Item("VIDEO", v.id(), v.title(), v.elapsed() / 60 + "분 " + v.elapsed() % 60 + "초부터 보기")).toList());
    }
}
