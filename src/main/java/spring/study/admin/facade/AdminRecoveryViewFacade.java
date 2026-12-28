package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import spring.study.admin.service.AdminRecoveryCodes;
import spring.study.admin.service.AdminTotp;

@Service
@RequiredArgsConstructor
public class AdminRecoveryViewFacade {
    private final AdminRecoveryCodes recovery;
    private final AdminTotp totp;

    @Transactional(readOnly = true)
    public String page(Long id, boolean recent, Model model) {
        model.addAttribute("recent", recent);
        model.addAttribute("totpEnabled", totp.enabled(id));
        model.addAttribute("totpConfigured", totp.configured());
        model.addAttribute("status", recovery.status(id));
        return "admin/recovery-codes";
    }
}
