package spring.study.collection.controller;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import spring.study.collection.facade.CollectionViewFacade;

@RequiredArgsConstructor
@Controller
@RequestMapping("/collection")
public class CollectionViewController {
    private final CollectionViewFacade facade;

    @GetMapping("")
    public String collectionMain(Model model) {
        return facade.collectionMain(model);
    }
}
