package spring.study.forbidden.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import spring.study.common.web.ApiResponses;
import spring.study.forbidden.dto.ForbiddenChangeRequestDto;
import spring.study.forbidden.dto.ForbiddenRequestDto;
import spring.study.forbidden.entity.Status;
import spring.study.forbidden.service.ForbiddenService;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class ForbiddenApiFacade {
    private final ForbiddenService forbiddenService;

    public ResponseEntity<?> updateStatus(Status status, ForbiddenChangeRequestDto dto) {
        return ApiResponses.ok(Map.of(
                "result", forbiddenService.updateStatus(status, dto.getIdList())
        ));
    }

    public ResponseEntity<?> wordSave(ForbiddenRequestDto dto) {
        return ApiResponses.ok(Map.of("result", forbiddenService.register(dto.getWord(), dto.getRisk()).getId()));
    }
}
