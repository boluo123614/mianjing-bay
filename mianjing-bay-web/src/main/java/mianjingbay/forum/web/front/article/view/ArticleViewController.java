package mianjingbay.forum.web.front.article.view;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.ArticleReadTypeEnum;
import mianjingbay.forum.api.model.enums.column.ColumnStatusEnum;
import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.api.model.vo.article.dto.ArticleDTO;
import mianjingbay.forum.api.model.vo.article.dto.ArticleOtherDTO;
import mianjingbay.forum.api.model.vo.article.dto.CategoryDTO;
import mianjingbay.forum.api.model.vo.article.dto.ColumnDTO;
import mianjingbay.forum.api.model.vo.article.dto.PayConfirmDTO;
import mianjingbay.forum.api.model.vo.comment.dto.TopCommentDTO;
import mianjingbay.forum.api.model.vo.recommend.SideBarDTO;
import mianjingbay.forum.api.model.vo.user.dto.UserStatisticInfoDTO;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.core.util.MarkdownConverter;
import mianjingbay.forum.core.util.SpringUtil;
import mianjingbay.forum.core.util.StrUtil;
import mianjingbay.forum.service.article.conveter.PayConverter;
import mianjingbay.forum.service.article.repository.entity.ColumnArticleDO;
import mianjingbay.forum.service.article.service.ArticlePayService;
import mianjingbay.forum.service.article.service.ArticleReadService;
import mianjingbay.forum.service.article.service.CategoryService;
import mianjingbay.forum.service.article.service.ColumnService;
import mianjingbay.forum.service.article.service.TagService;
import mianjingbay.forum.service.comment.service.CommentReadService;
import mianjingbay.forum.service.sidebar.service.SidebarService;
import mianjingbay.forum.service.user.service.UserService;
import mianjingbay.forum.web.error.ErrorViewFactory;
import mianjingbay.forum.web.front.article.vo.ArticleDetailVo;
import mianjingbay.forum.web.front.article.vo.ArticleEditVo;
import mianjingbay.forum.web.global.BaseViewController;
import mianjingbay.forum.web.global.GlobalInitService;
import mianjingbay.forum.web.global.SeoInjectService;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.view.RedirectView;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 文章
 * todo: 所有的入口都放在一个Controller，会导致功能划分非常混乱
 * ： 文章列表
 * ： 文章编辑
 * ： 文章详情
 * ---
 *  - 返回视图 view
 *  - 返回json数据
 *
 * @author yihui
 */
@Controller
@RequestMapping(path = "article")
public class ArticleViewController extends BaseViewController {
    @Autowired
    private ArticleReadService articleService;

    @Autowired
    private ErrorViewFactory errorViewFactory;

    @Autowired
    private CategoryService categoryService;

    @Autowired
    private TagService tagService;

    @Autowired
    private UserService userService;

    @Autowired
    private CommentReadService commentService;

    @Autowired
    private SidebarService sidebarService;

    @Autowired
    private ColumnService columnService;

    @Autowired
    private ArticlePayService articlePayService;

    /**
     * 文章编辑页
     *
     * @param articleId
     * @return
     */
    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "edit")
    public String edit(@RequestParam(required = false) Long articleId, Model model) {
        ArticleEditVo vo = new ArticleEditVo();
        if (articleId != null) {
            ArticleDTO article = articleService.queryDetailArticleInfo(articleId);
            vo.setArticle(article);
            if (!Objects.equals(article.getAuthor(), ReqInfoContext.getReqInfo().getUserId())) {
                // 没有权限
                model.addAttribute("toast", "内容不存在");
                return "redirect:403";
            }

            List<CategoryDTO> categoryList = categoryService.loadAllCategories();
            categoryList.forEach(s -> {
                s.setSelected(s.getCategoryId().equals(article.getCategory().getCategoryId()));
            });
            vo.setCategories(categoryList);
            vo.setTags(article.getTags());
        } else {
            List<CategoryDTO> categoryList = categoryService.loadAllCategories();
            vo.setCategories(categoryList);
            vo.setTags(Collections.emptyList());
        }
        model.addAttribute("vo", vo);
        return "views/article-edit/index";
    }


    /**
     * 新的文章详情页URL (SEO优化版本)
     * URL格式: /article/detail/{articleId}/{urlSlug}
     * 示例: /article/detail/123/spring-boot-tutorial
     *
     * @param articleId 文章ID
     * @param urlSlug   URL友好的文章标识
     * @param model     视图模型
     * @return 视图名称或重定向URL
     */
    // articleId 限定为数字：外站的相对链接会打出 /article/detail/forum-web 这类地址，
    // 不加约束时会走到 Long 转换失败 → 500，对爬虫是"服务器错误"信号，限定后自然 404
    @GetMapping("detail/{articleId:\\d+}/{urlSlug}")
    public ModelAndView detailWithSlug(@PathVariable(name = "articleId") Long articleId,
                                       @PathVariable(name = "urlSlug") String urlSlug,
                                       Model model) throws IOException {
        ArticleDTO articleDTO = articleService.queryArticleRoute(articleId);

        // 针对专栏文章，做一个重定向
        ColumnArticleDO columnArticle = columnService.getColumnArticleRelation(articleId);
        if (columnArticle != null) {
            return redirectToArticleSlug(columnArticle, articleDTO, model);
        }

        if (StringUtils.isNotBlank(articleDTO.getUrlSlug())) {
            return new ModelAndView(permanentRedirect(buildArticleUrl(articleDTO.getUrlSlug())));
        }
        return new ModelAndView(permanentRedirect("/article/detail/" + articleId));
    }

    /**
     * 旧的文章详情页URL (仅ID版本,兼容性保留)
     * URL格式: /article/detail/{articleId}
     * 直接显示内容,不重定向(保持向后兼容)
     *
     * @param articleId 文章ID
     * @param model     视图模型
     * @return 视图名称
     */
    @GetMapping("detail/{articleId:\\d+}")
    public ModelAndView detail(@PathVariable(name = "articleId") Long articleId,
                              Model model) throws IOException {
        // 针对专栏文章，做一个重定向
        ColumnArticleDO columnArticle = columnService.getColumnArticleRelation(articleId);
        if (columnArticle != null) {
            // 检查教程发布状态
            ColumnDTO column = columnService.queryBasicColumnInfo(columnArticle.getColumnId());
            Long loginUserId = ReqInfoContext.getReqInfo().getUserId();
            
            // 教程未发布 && 不是作者本人 → 拒绝访问
            if (column.getState() == ColumnStatusEnum.OFFLINE.getCode()) {
                if (loginUserId == null || !loginUserId.equals(column.getAuthor())) {
                    model.addAttribute("toast", "教程未发布，暂时无法访问");
                    return errorViewFactory.forbidden();
                }
                // 作者本人可以预览未发布的教程
            }
            
            ArticleDTO articleDTO = articleService.queryArticleRoute(articleId);
            return redirectToArticleSlug(columnArticle, articleDTO, model);
        }

        ArticleDTO articleDTO = articleService.queryArticleRoute(articleId);
        if (StringUtils.isNotBlank(articleDTO.getUrlSlug())) {
            return new ModelAndView(permanentRedirect(buildArticleUrl(articleDTO.getUrlSlug())));
        }
        return new ModelAndView(buildDetailView(articleId, model));
    }

    public ModelAndView detailByArticleId(Long articleId, Model model) throws IOException {
        return new ModelAndView(buildDetailView(articleId, model));
    }

    private ModelAndView redirectToArticleSlug(ColumnArticleDO columnArticle, ArticleDTO articleDTO, Model model) {
        ColumnDTO column = columnService.queryBasicColumnInfo(columnArticle.getColumnId());
        Long loginUserId = ReqInfoContext.getReqInfo().getUserId();

        // 教程未发布 && 不是作者本人 → 拒绝访问
        if (column.getState() == ColumnStatusEnum.OFFLINE.getCode()) {
            if (loginUserId == null || !loginUserId.equals(column.getAuthor())) {
                model.addAttribute("toast", "教程未发布，暂时无法访问");
                return errorViewFactory.forbidden();
            }
        }

        if (StringUtils.isNotBlank(articleDTO.getUrlSlug())) {
            return new ModelAndView(permanentRedirect(buildArticleUrl(articleDTO.getUrlSlug())));
        }
        String columnKey = StringUtils.isNotBlank(column.getUrlSlug()) ? column.getUrlSlug() : String.valueOf(column.getColumnId());
        return new ModelAndView(permanentRedirect("/column/" + columnKey + "/" + columnArticle.getSection()));
    }

    private String buildArticleUrl(String urlSlug) {
        return "/" + urlSlug;
    }

    private RedirectView permanentRedirect(String url) {
        RedirectView redirectView = new RedirectView(url);
        redirectView.setStatusCode(HttpStatus.MOVED_PERMANENTLY);
        redirectView.setContextRelative(true);
        return redirectView;
    }

    /**
     * 构建文章详情页视图
     * 提取公共逻辑,避免代码重复
     *
     * @param articleId 文章ID
     * @param model     视图模型
     * @return 视图名称
     */
    private String buildDetailView(Long articleId, Model model) throws IOException {
        ArticleDetailVo vo = new ArticleDetailVo();
        // 文章相关信息
        ArticleDTO articleDTO = articleService.queryFullArticleInfo(articleId, ReqInfoContext.getReqInfo().getUserId());
        // 根据文章类型，来自动处理文章内容
        String content = articleDTO.getContent();
        // 返回给前端页面时，转换为html格式
        articleDTO.setContent(StrUtil.stabilizeHtmlImages(MarkdownConverter.markdownToHtml(content)));
        vo.setArticle(articleDTO);
        // 面经详情沿用文章 URL/正文，但导航应归属“面经库”，而不是让首页错误高亮。
        if (articleDTO.getExperience() != null) {
            ((ServletRequestAttributes) RequestContextHolder.currentRequestAttributes()).getRequest()
                    .setAttribute(GlobalInitService.CURRENT_DOMAIN_ATTRIBUTE, "experience");
        }

        // 评论信息
        List<TopCommentDTO> comments = commentService.getArticleComments(articleId, PageParam.newPageInstance(1L, 10L));
        vo.setComments(comments);
        vo.setTopCommentTotal(commentService.queryTopCommentCount(articleId));

        // 热门评论
        TopCommentDTO hotComment = commentService.queryHotComment(articleId);
        vo.setHotComment(hotComment);

        // 查询文章的划线评论，用于高亮显示
        List<TopCommentDTO> highlightComments = commentService.queryHighlightComments(articleId);
        vo.setHighlightComments(highlightComments);

        // 作者信息
        UserStatisticInfoDTO user = userService.queryUserInfoWithStatistic(articleDTO.getAuthor());
        articleDTO.setAuthorName(user.getUserName());
        articleDTO.setAuthorAvatar(user.getPhoto());
        if (articleDTO.getReadType().equals(ArticleReadTypeEnum.PAY_READ.getType())) {
            // 付费阅读的文章，构建收款码信息
            user.setPayQrCodes(PayConverter.formatPayCodeInfo(user.getPayCode()));
        }
        vo.setAuthor(user);

        // 其他信息封装
        ArticleOtherDTO other = new ArticleOtherDTO();
        other.setReadType(articleDTO.getReadType());
        vo.setOther(other);

        // 打赏用户列表
        if (Objects.equals(articleDTO.getReadType(), ArticleReadTypeEnum.PAY_READ.getType())) {
            vo.setPayUsers(articlePayService.queryPayUsers(articleId));
        } else {
            vo.setPayUsers(Collections.emptyList());
        }

        // 详情页的侧边推荐信息
        List<SideBarDTO> sideBars = sidebarService.queryArticleDetailSidebarList(articleDTO.getAuthor(), articleDTO.getArticleId());
        vo.setSideBarItems(sideBars);
        model.addAttribute("vo", vo);

        SpringUtil.getBean(SeoInjectService.class).initColumnSeo(vo);
        return "views/article-detail/index";
    }


    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "payConfirm")
    public String payConfirm(@RequestParam("payId") Long payId, Model model) {
        PayConfirmDTO confirmDTO = articlePayService.buildPayConfirmInfo(payId, null);
        if (!ReqInfoContext.getReqInfo().getUserId().equals(confirmDTO.getReceiveUserId())) {
            return "redirect:/error/403";
        }
        model.addAttribute("vo", confirmDTO);
        return "PayConfirm";
    }
}
