package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import spring.study.appeal.dto.AppealResponseDto;
import spring.study.appeal.entity.Appeal;
import spring.study.appeal.entity.AppealStatus;
import spring.study.appeal.service.AppealService;
import spring.study.common.web.ApiResponses;
import spring.study.notification.entity.Group;
import spring.study.notification.service.NotificationService;
import spring.study.sanction.service.MemberSanctionService;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminAppealApiFacade {
    private final AppealService appealService;
    private final MemberSanctionService sanctions;
    private final NotificationService notifications;

    public ResponseEntity<?> findAppeals(AppealStatus status, int page, int size) {
        Page<AppealResponseDto> appeals = appealService.findAll(status, page, size);

        return ApiResponses.ok(Map.of(
                "result", appeals.getTotalElements(),
                "list", appeals.getContent(),
                "page", appeals.getNumber(),
                "totalPages", appeals.getTotalPages(),
                "totalElements", appeals.getTotalElements()
        ));
    }

    @Transactional
    public ResponseEntity<?> acceptAppeal(Long appealId) {
        Appeal appeal = appealService.changeStatus(appealId, AppealStatus.ACCEPTED);
        sanctions.unblock(appeal.getMember(), appeal.getRelatedSanction());
        notifications.createNotification(appeal.getMember(), "상소가 받아들여져 계정 차단이 해제되었습니다", Group.ADMIN);

        return ApiResponses.ok(Map.of(
                "result", appealId,
                "message", "회원 차단을 해제하고 상소를 승인했습니다"
        ));
    }

    @Transactional
    public ResponseEntity<?> rejectAppeal(Long appealId) {
        Appeal appeal = appealService.changeStatus(appealId, AppealStatus.REJECTED);
        notifications.createNotification(appeal.getMember(), "제출한 상소문이 반려되었습니다", Group.ADMIN);

        return ApiResponses.ok(Map.of("result", appealId, "message", "상소문을 반려했습니다"));
    }
}
