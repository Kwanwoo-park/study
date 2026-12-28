package spring.study.admin.facade;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.ui.Model;
import spring.study.admin.component.ServiceReview;

@Service
@RequiredArgsConstructor
public class ServiceReviewViewFacade {
    private final ServiceReview review;

    public String overview(Model model) {
        ServiceReview.Overview snapshot = review.overview();
        model.addAttribute("audit", snapshot.audit());
        model.addAttribute("pushRows", snapshot.pushRows());
        model.addAttribute("days", snapshot.days());
        model.addAttribute("release", snapshot.release());
        model.addAttribute("features", snapshot.features());
        model.addAttribute("adminTab", "review");
        return "admin/administrator";
    }
}
