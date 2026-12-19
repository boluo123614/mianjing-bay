package mianjingbay.forum.web.front.experience.rest;

import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.article.dto.ArticleDTO;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.ResVo;
import mianjingbay.forum.api.model.vo.experience.ExperienceCursorPageVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceDetailDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextResultVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceMineReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceOptionsDTO;
import mianjingbay.forum.api.model.vo.experience.ExperiencePostReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceSubscriptionDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSubscriptionReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceVersionReq;
import mianjingbay.forum.core.permission.Permission;
import mianjingbay.forum.core.permission.UserRole;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.service.ArticleReadService;
import mianjingbay.forum.service.experience.service.ExperienceReadService;
import mianjingbay.forum.service.experience.service.ExperienceWriteService;
import mianjingbay.forum.service.experience.service.ExperienceSubscriptionService;
import mianjingbay.forum.service.experience.search.ExperienceFullTextSearchService;
import io.swagger.annotations.Api;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.List;

@RestController
@Api(value = "结构化面经", tags = "结构化面经")
@RequestMapping(path = "/article/experience/api")
public class ExperienceRestController {
    private final ExperienceReadService readService;
    private final ExperienceWriteService writeService;
    private final ArticleReadService articleReadService;
    private final ExperienceFullTextSearchService fullTextSearchService;
    private final ExperienceSubscriptionService subscriptionService;

    public ExperienceRestController(ExperienceReadService readService, ExperienceWriteService writeService,
                                    ArticleReadService articleReadService,
                                    ExperienceFullTextSearchService fullTextSearchService,
                                    ExperienceSubscriptionService subscriptionService) {
        this.readService = readService;
        this.writeService = writeService;
        this.articleReadService = articleReadService;
        this.fullTextSearchService = fullTextSearchService;
        this.subscriptionService = subscriptionService;
    }

    @GetMapping(path = "list")
    public ResVo<ExperienceCursorPageVO> list(@ModelAttribute ExperienceSearchReq req) {
        return ResVo.ok(readService.search(req));
    }

    @GetMapping(path = "companies")
    public ResVo<List<mianjingbay.forum.api.model.vo.experience.CompanyDTO>> companies() {
        return ResVo.ok(readService.directory());
    }

    @GetMapping(path = "options")
    public ResVo<ExperienceOptionsDTO> options() {
        return ResVo.ok(readService.options());
    }

    @GetMapping(path = "search")
    public ResVo<ExperienceFullTextResultVO> search(@ModelAttribute ExperienceFullTextReq req) {
        return ResVo.ok(fullTextSearchService.search(req));
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "mine")
    public ResVo<ExperienceCursorPageVO> mine(@ModelAttribute ExperienceMineReq req) {
        return ResVo.ok(readService.listMine(ReqInfoContext.getReqInfo().getUserId(), req));
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "edit")
    public ResVo<ArticleDTO> editable(@RequestParam("articleId") Long articleId) {
        ArticleDTO article = articleReadService.queryDetailArticleInfo(articleId);
        Long current = ReqInfoContext.getReqInfo().getUserId();
        if (article.getExperience() == null) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "普通文章请使用原编辑页");
        }
        if (!Objects.equals(article.getAuthor(), current)) {
            throw ExceptionUtil.of(StatusEnum.FORBID_ERROR_MIXED, "请确认面经是否属于您");
        }
        return ResVo.ok(article);
    }

    @Permission(role = UserRole.LOGIN)
    @PostMapping(path = "save")
    public ResVo<Map<String, Object>> save(@RequestBody ExperiencePostReq req) {
        Long articleId = writeService.save(req, ReqInfoContext.getReqInfo().getUserId());
        ArticleDO article = articleReadService.queryBasicArticle(articleId);
        ExperienceDetailDTO detail = readService.queryDetail(articleId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("articleId", articleId);
        result.put("urlSlug", article == null ? null : article.getUrlSlug());
        result.put("status", article == null ? null : article.getStatus());
        result.put("version", detail == null || detail.getMeta() == null ? null : detail.getMeta().getVersion());
        return ResVo.ok(result);
    }

    @Permission(role = UserRole.LOGIN)
    @PostMapping(path = "delete")
    public ResVo<String> delete(@RequestBody ExperienceVersionReq req) {
        writeService.deleteByAuthor(req == null ? null : req.getArticleId(),
                req == null ? null : req.getExpectedVersion(), ReqInfoContext.getReqInfo().getUserId());
        return ResVo.ok();
    }

    @Permission(role = UserRole.LOGIN)
    @GetMapping(path = "subscriptions")
    public ResVo<List<ExperienceSubscriptionDTO>> mySubscriptions() {
        return ResVo.ok(subscriptionService.mine(ReqInfoContext.getReqInfo().getUserId()));
    }

    @Permission(role = UserRole.LOGIN)
    @PostMapping(path = "subscriptions/subscribe")
    public ResVo<String> subscribe(@RequestBody ExperienceSubscriptionReq req) {
        subscriptionService.subscribe(ReqInfoContext.getReqInfo().getUserId(), req);
        return ResVo.ok();
    }

    @Permission(role = UserRole.LOGIN)
    @PostMapping(path = "subscriptions/unsubscribe")
    public ResVo<String> unsubscribe(@RequestBody ExperienceSubscriptionReq req) {
        subscriptionService.unsubscribe(ReqInfoContext.getReqInfo().getUserId(), req);
        return ResVo.ok();
    }
}
