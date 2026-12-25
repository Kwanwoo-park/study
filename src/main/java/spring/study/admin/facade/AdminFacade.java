package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.dto.AdminNewBoardResponseDto;
import spring.study.admin.dto.SystemIncidentResponseDto;
import spring.study.admin.entity.SystemIncident;
import spring.study.admin.service.SystemIncidentService;
import spring.study.board.service.BoardService;
import spring.study.chat.service.ChatMessageService;
import spring.study.chat.service.ChatRoomService;
import spring.study.common.dto.IpLocationResponse;
import spring.study.common.service.IpLocationService;
import spring.study.jwt.dto.AdminTokenSessionResponse;
import spring.study.jwt.entity.RefreshToken;
import spring.study.member.dto.MemberRequestDto;
import spring.study.member.entity.Member;
import spring.study.member.entity.Role;
import spring.study.member.service.MemberService;
import spring.study.common.service.OnlineUserService;
import spring.study.jwt.service.RefreshTokenService;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminFacade {
    private static final PageRequest ACTIVITY = PageRequest.of(0, 20);

    private final ChatRoomService rooms;
    private final MemberService memberService;
    private final BoardService boardService;
    private final IpLocationService ipLocationService;
    private final ChatMessageService chatMessageService;
    private final SystemIncidentService incidents;
    private final OnlineUserService onlineUserService;
    private final RefreshTokenService refreshTokenService;
    private final DeploymentMetadata deploymentMetadata;

    private ResponseEntity<?> activity(Page<?> page) {
        return activity(page.getTotalElements(), page.getContent());
    }

    private ResponseEntity<?> activity(long count, List<?> items) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("result", 1L, "count", count, "list", items));
    }

    public ResponseEntity<?> memberOnline() {
        var ids = onlineUserService.findOnlineMemberIds();
        return activity(ids.size(), memberService.findMember(ids.stream().limit(ACTIVITY.getPageSize()).toList()));
    }

    public ResponseEntity<?> newMember() {
        var now = LocalDateTime.now();
        return activity(memberService.findNewUser(now.minusDays(1), now, ACTIVITY));
    }

    public ResponseEntity<?> newBoard() {
        var now = LocalDateTime.now();
        return activity(boardService.findNewBoard(now.minusDays(7), now, ACTIVITY).map(AdminNewBoardResponseDto::new));
    }

    public ResponseEntity<?> chatRooms(String query, int page) {
        var result = rooms.adminRooms(query, page);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "rooms", result.getContent(), "hasNext", result.hasNext(), "offset", result.getPageable().getOffset()));
    }

    public ResponseEntity<?> chatRooms() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(Map.of("rooms", rooms.adminRooms()));
    }

    public ResponseEntity<?> chattingActive() {
        var now = LocalDateTime.now();
        return activity(chatMessageService.findActiveChatting(now.minusHours(1), now, ACTIVITY));
    }

    public ResponseEntity<?> systemIncidents() {
        var pending = incidents.recentPending();
        var locations = ipLocationService.cachedLocations(pending.stream().map(SystemIncident::getRequestIp).toList());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 1L,
                "unacknowledgedCount", incidents.countUnacknowledged(),
                "deployment", deploymentMetadata.snapshot(),
                "list", pending.stream()
                        .map(incident -> new SystemIncidentResponseDto(incident,
                                locations.getOrDefault(incident.getRequestIp(), IpLocationResponse.unknown())))
                        .toList()
        ));
    }

    public ResponseEntity<?> incidentLocation(long id) {
        String ip = incidents.findRequestIp(id);
        if (ip == null) return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(IpLocationResponse.unknown());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(ipLocationService.find(ip));
    }

    public ResponseEntity<?> tokenSessions() {
        List<RefreshToken> tokens = refreshTokenService.findAllMemberIds();
        Map<Long, Member> members = memberService.findAllById(tokens.stream().map(RefreshToken::getMemberId).distinct().toList());

        var locations = ipLocationService.cachedLocations(tokens.stream().map(RefreshToken::getIpAddress).toList());
        List<AdminTokenSessionResponse> sessions = tokens.stream()
                .map(token -> {
                    Member member = members.get(token.getMemberId());
                    String email = member == null ? null : member.getEmail();

                    return new AdminTokenSessionResponse(token, email,
                            locations.getOrDefault(token.getIpAddress(), IpLocationResponse.unknown()));
                })
                .toList();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of(
                "result", 1L,
                "count", sessions.size(),
                "list", sessions
        ));
    }

    public ResponseEntity<?> acknowledgeIncident(Long id) {
        incidents.acknowledge(id);
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "message", "장애 기록을 확인 처리했습니다"
        ));
    }

    public ResponseEntity<?> acknowledgeAllIncidents() {
        int acknowledgedCount = incidents.acknowledgeAll();
        return ResponseEntity.ok(Map.of(
                "result", 1L,
                "acknowledgedCount", acknowledgedCount,
                "message", acknowledgedCount > 0
                        ? acknowledgedCount + "건의 장애 기록을 모두 확인 처리했습니다"
                        : "확인할 장애 기록이 없습니다"
        ));
    }

    public ResponseEntity<?> memberPermit(MemberRequestDto requestDto) {
        Long id = memberId(requestDto);
        memberService.activate(id);
        return ResponseEntity.ok(Map.of("result", memberService.updateRole(id, Role.USER)));
    }

    public ResponseEntity<?> memberDeny(MemberRequestDto requestDto) {
        Long id = memberId(requestDto);
        memberService.ban(id);
        return ResponseEntity.ok(Map.of("result", memberService.updateRole(id, Role.DENIED)));
    }

    private Long memberId(MemberRequestDto request) {
        if (request.getId() != null) return request.getId();
        if (request.getEmail() == null || request.getEmail().isBlank()) throw new IllegalArgumentException("회원 정보가 필요합니다.");
        return memberService.findMember(request.getEmail()).getId();
    }
}
