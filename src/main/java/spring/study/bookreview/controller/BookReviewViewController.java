package spring.study.bookreview.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import spring.study.bookreview.facade.BookReviewViewFacade;

@Controller
@RequiredArgsConstructor
@RequestMapping("/book-reviews")
public class BookReviewViewController {
    private final BookReviewViewFacade facade;

    @GetMapping
    public String list(@RequestParam(defaultValue = "") String keyword,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        return facade.list(keyword, page, model);
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        return facade.detail(id, model);
    }

    @GetMapping("/write")
    public String write(Model model) {
        return facade.write(model);
    }

    @GetMapping("/{id}/edit")
    public String edit(@PathVariable Long id, Model model) {
        return facade.edit(id, model);
    }

}
