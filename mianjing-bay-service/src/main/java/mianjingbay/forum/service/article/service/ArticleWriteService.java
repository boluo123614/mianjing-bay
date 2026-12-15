package mianjingbay.forum.service.article.service;

import mianjingbay.forum.api.model.vo.article.ArticlePostReq;

public interface ArticleWriteService {

    /**
     * 保存or更新文章
     *
     * @param req    上传的文章体
     * @param author 作者
     * @return 返回文章主键
     */
    Long saveArticle(ArticlePostReq req, Long author);

    /**
     * 仅供面经领域服务在已开启的外层事务中调用。
     * 普通文章入口仍使用 {@link #saveArticle(ArticlePostReq, Long)}，已有面经不能被其绕过校验。
     */
    Long saveExperienceArticle(ArticlePostReq req, Long author);

    /**
     * 删除文章
     *
     * @param articleId   文章id
     * @param loginUserId 执行操作的用户
     */
    void deleteArticle(Long articleId, Long loginUserId);
}
