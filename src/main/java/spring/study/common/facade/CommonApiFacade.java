package spring.study.common.facade;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.validation.BindingResult;
import spring.study.common.web.ApiResponses;

import java.util.Map;

@Service
public class CommonApiFacade {

    public ResponseEntity<?> validationFailure(BindingResult bindingResult, String fallbackMessage) {
        String message = bindingResult.getFieldErrors().isEmpty() ? fallbackMessage : bindingResult.getFieldErrors().get(0).getDefaultMessage();

        return ApiResponses.badRequest(Map.of(
                "message", message == null ? fallbackMessage : message
        ));
    }

    public ResponseEntity<?> wrongAccess() {
        return ApiResponses.status(HttpStatus.UNAUTHORIZED, Map.of(
                "message", "잘못된 접근입니다"
        ));
    }
}
