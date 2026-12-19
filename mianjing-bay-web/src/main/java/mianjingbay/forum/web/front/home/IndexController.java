package mianjingbay.forum.web.front.home;

import mianjingbay.forum.web.front.home.helper.IndexRecommendHelper;
import mianjingbay.forum.web.front.home.vo.IndexVo;
import mianjingbay.forum.web.global.BaseViewController;
import mianjingbay.forum.service.article.service.CategoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import javax.servlet.http.HttpServletRequest;

/**
 * @author YiHui
 * @date 2022/7/6
 */
@Controller
public class IndexController extends BaseViewController {
    @Autowired
    private IndexRecommendHelper indexRecommendHelper;
    @Autowired
    private CategoryService categoryService;

    @GetMapping(path = {"/", "", "/index", "/login"})
    public String index(Model model, HttpServletRequest request) {
        String activeTab = request.getParameter("category");
        if (activeTab == null && !"articles".equals(request.getParameter("tab"))) {
            model.addAttribute("topics", categoryService.loadAllCategories());
            return "views/home/bay";
        }
        IndexVo vo = indexRecommendHelper.buildIndexVo(activeTab);
        model.addAttribute("vo", vo);
        return "views/home/index";
    }
}
