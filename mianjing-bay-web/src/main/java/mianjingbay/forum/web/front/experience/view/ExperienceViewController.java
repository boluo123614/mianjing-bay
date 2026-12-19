package mianjingbay.forum.web.front.experience.view;

import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.PageVo;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.service.article.service.CategoryService;
import mianjingbay.forum.service.article.service.TagService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Collections;
import java.util.List;

@Controller
@RequestMapping(path = "/article/experience")
public class ExperienceViewController {
    private final CategoryService categoryService;
    private final TagService tagService;

    public ExperienceViewController(CategoryService categoryService, TagService tagService) {
        this.categoryService = categoryService;
        this.tagService = tagService;
    }

    @GetMapping(path = {"", "/"})
    public String list() {
        return "views/experience/index";
    }

    @GetMapping(path = "/search")
    public String search() {
        return "views/experience/index";
    }

    @GetMapping(path = "/companies")
    public String companies() {
        return "views/experience/companies";
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "/subscriptions")
    public String subscriptions() {
        return "views/experience/subscriptions";
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "/mine")
    public String mine() {
        return "views/experience/mine";
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "/edit")
    public String edit(@RequestParam(name = "articleId", required = false) Long articleId, Model model) {
        model.addAttribute("articleId", articleId);
        model.addAttribute("categories", categoryService.loadAllCategories());
        PageVo<TagDTO> tags = tagService.queryTags(null, PageParam.newPageInstance(1L, 100L));
        List<TagDTO> tagList = tags == null || tags.getList() == null ? Collections.emptyList() : tags.getList();
        model.addAttribute("tags", tagList);
        return "views/experience/edit";
    }
}
