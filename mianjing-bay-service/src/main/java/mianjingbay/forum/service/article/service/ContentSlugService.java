package mianjingbay.forum.service.article.service;

import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.core.util.UrlSlugUtil;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnInfoDO;
import mianjingbay.forum.service.article.repository.mapper.ContentSlugMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

@Service
public class ContentSlugService {
    private static final String ARTICLE = "article";
    private static final String COLUMN = "column";
    private static final int MAX_ATTEMPTS = 100;
    private static final Pattern ARTICLE_SLUG = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    // 根级页面、接口、静态资源前缀和教程的 readme 特殊路由。
    private static final Set<String> RESERVED = new HashSet<>(Arrays.asList(
            "actuator", "admin", "admin-view", "ai", "aliyun-vod", "api", "article", "assets",
            "category", "chat", "column", "comment", "css", "dict", "editormd", "error", "gpt",
            "image", "img", "index", "js", "llms", "login", "loginbytoken", "logout", "manifest",
            "mini", "notice", "notify", "rank", "readme", "robots", "search", "sitemap", "sol",
            "static", "subscribe", "tag", "test", "testknife4j", "user", "userpwd", "v2", "v3",
            "video", "webjars", "wx", "zsxq"));

    private final ArticleDao articleDao;
    private final ColumnDao columnDao;
    private final ContentSlugMapper claims;

    public ContentSlugService(ArticleDao articleDao, ColumnDao columnDao, ContentSlugMapper claims) {
        this.articleDao = articleDao;
        this.columnDao = columnDao;
        this.claims = claims;
    }

    public String suggestArticleSlug(String title, Long articleId) {
        String candidate = UrlSlugUtil.generateUniqueSlug(title, articleId);
        return isAllowedArticleSlug(candidate) ? candidate : UrlSlugUtil.withSlugSuffix("article-" + candidate, "");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String assignArticleSlug(ArticleDO article, String supplied) {
        String input = StringUtils.trimToNull(supplied);
        String slug;
        if (input != null) {
            slug = input.toLowerCase(Locale.ROOT);
            if (!isAllowedArticleSlug(slug)) {
                throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED,
                        "文章 Slug 须由小写字母、数字和单个连字符组成，最多 100 字符，且不能使用保留地址");
            }
            if (!claim(slug, ARTICLE, article.getId())) {
                throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "文章 Slug 已被占用，请更换");
            }
        } else {
            String title = StringUtils.defaultIfBlank(article.getShortTitle(), article.getTitle());
            String base = UrlSlugUtil.articleSlugBase(title);
            String suffix = "-" + article.getId();
            slug = allocate(base, suffix, ARTICLE, article.getId());
        }

        ArticleDO update = new ArticleDO();
        update.setId(article.getId());
        update.setUrlSlug(slug);
        if (!articleDao.updateById(update)) {
            throw new IllegalStateException("Could not assign article slug");
        }
        article.setUrlSlug(slug);
        return slug;
    }

    public void requireUnchangedArticleSlug(String stored, String supplied) {
        String input = StringUtils.trimToNull(supplied);
        if (input != null && !input.equals(stored) && !input.toLowerCase(Locale.ROOT).equals(stored)) {
            throw ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "已有文章的地址不能通过编辑修改");
        }
    }

    @Transactional(rollbackFor = Exception.class)
    public String fillMissingArticleSlug(Long articleId, String supplied) {
        ArticleDO article = articleDao.getByIdForUpdate(articleId);
        if (article == null) {
            throw ExceptionUtil.of(StatusEnum.ARTICLE_NOT_EXISTS, articleId);
        }
        if (StringUtils.isNotBlank(article.getUrlSlug())) {
            requireUnchangedArticleSlug(article.getUrlSlug(), supplied);
            return article.getUrlSlug();
        }
        return assignArticleSlug(article, supplied);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public String assignColumnSlug(String base, Long columnId) {
        return allocate(base, "", COLUMN, columnId);
    }

    @Transactional(rollbackFor = Exception.class)
    public String ensureColumnSlug(Long columnId) {
        ColumnInfoDO current = columnDao.getByIdForUpdate(columnId);
        if (current == null) {
            throw ExceptionUtil.of(StatusEnum.COLUMN_NOT_EXISTS, columnId);
        }
        if (UrlSlugUtil.isCanonicalSlug(current.getUrlSlug())) {
            return current.getUrlSlug();
        }
        String base = UrlSlugUtil.generateSlug(current.getColumnName());
        String slug = assignColumnSlug(StringUtils.defaultIfBlank(base, COLUMN), columnId);
        ColumnInfoDO update = new ColumnInfoDO();
        update.setId(columnId);
        update.setUrlSlug(slug);
        if (!columnDao.updateById(update)) {
            throw new IllegalStateException("Could not assign column slug");
        }
        return slug;
    }

    private String allocate(String base, String suffix, String kind, Long id) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            String tail = attempt == 1 ? suffix : suffix + "-" + attempt;
            String slug = UrlSlugUtil.withSlugSuffix(base, tail);
            if (UrlSlugUtil.isCanonicalSlug(slug) && !RESERVED.contains(slug) && claim(slug, kind, id)) {
                return slug;
            }
        }
        throw ExceptionUtil.of(StatusEnum.UNEXPECT_ERROR, "暂时无法分配内容地址，请稍后重试");
    }

    private boolean claim(String slug, String kind, Long id) {
        // 旧库允许重复 Slug，保留原行并检查现有地址。新分配由共享主键处理并发竞争。
        if (articleDao.existsHistoricalSlug(slug) || columnDao.existsUrlSlug(slug, null)) {
            return false;
        }
        try {
            return claims.insertClaim(slug, kind, id) == 1;
        } catch (DuplicateKeyException conflict) {
            // 已登记的专栏可以取回自己的旧地址，其他内容不能占用该地址。
            return COLUMN.equals(kind) && claims.findOwnedClaim(slug, kind, id) != null;
        }
    }

    private boolean isAllowedArticleSlug(String slug) {
        return slug.length() <= UrlSlugUtil.MAX_SLUG_LENGTH && ARTICLE_SLUG.matcher(slug).matches()
                && !StringUtils.isNumeric(slug) && !RESERVED.contains(slug);
    }
}
