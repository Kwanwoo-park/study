package spring.study.admin.component;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import spring.study.admin.dto.Audit;
import spring.study.admin.dto.DeploymentInfo;
import spring.study.admin.service.LedgerCheck;
import spring.study.member.dto.MobileCapabilities;
import spring.study.notification.entity.PushDevice;
import spring.study.notification.push.PushDelivery;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ServiceReview {
    private final LedgerCheck ledger;
    private final PushDelivery push;
    private final ActivitySummary activity;
    private final DeploymentMetadata deployment;

    public record Overview(Audit audit, List<PushDelivery.Summary> pushRows, List<ActivitySummary.Day> days,
                           DeploymentInfo release, List<String> features) {}

    public Overview overview() {
        if (ledger.latest() == null) ledger.check();
        List<PushDelivery.Summary> summaries = List.of(push.summary(PushDevice.Platform.ANDROID),
                push.summary(PushDevice.Platform.IOS), push.summary(PushDevice.Platform.MACOS));
        return new Overview(ledger.latest(), summaries, activity.snapshot(), deployment.snapshot(),
                MobileCapabilities.CURRENT.features());
    }
}
