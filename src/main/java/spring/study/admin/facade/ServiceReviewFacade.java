package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.admin.component.ActivitySummary;
import spring.study.admin.component.DeploymentMetadata;
import spring.study.admin.service.LedgerCheck;
import spring.study.member.dto.MobileCapabilities;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.push.PushDelivery;

@Service
@RequiredArgsConstructor
public class ServiceReviewFacade {
    private final LedgerCheck ledger;
    private final PushDelivery push;
    private final ActivitySummary activity;
    private final DeploymentMetadata deployment;

    public String overview(Model model) {
        if (ledger.latest() == null) ledger.check();
        model.addAttribute("audit", ledger.latest());
        model.addAttribute("pushRows", java.util.List.of(push.summary(PushDevice.Platform.ANDROID),
                push.summary(PushDevice.Platform.IOS), push.summary(PushDevice.Platform.MACOS)));
        model.addAttribute("days", activity.snapshot());
        model.addAttribute("release", deployment.snapshot());
        model.addAttribute("features", MobileCapabilities.CURRENT.features());
        return "admin/service-review";
    }
}
