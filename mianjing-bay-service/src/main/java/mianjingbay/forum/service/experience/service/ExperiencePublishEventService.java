package mianjingbay.forum.service.experience.service;

import lombok.extern.slf4j.Slf4j;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.enums.YesOrNoEnum;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperiencePublishEventMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
public class ExperiencePublishEventService {
    private final ExperiencePublishEventMapper events;
    private final ExperienceMetaMapper metaMapper;
    private final ArticleDao articleDao;

    public ExperiencePublishEventService(ExperiencePublishEventMapper events, ExperienceMetaMapper metaMapper,
                                         ArticleDao articleDao) {
        this.events = events;
        this.metaMapper = metaMapper;
        this.articleDao = articleDao;
    }

    /** Called only from the transaction that made a never-before-published experience public. */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public void enqueueFirstPublish(Long articleId) {
        ArticleDO article = articleDao.getById(articleId);
        ExperienceMetaDO meta = metaMapper.selectById(articleId);
        if (article == null || meta == null || meta.getFirstPublishedAt() == null
                || meta.getCompanyId() == null || meta.getJobPositionId() == null
                || article.getStatus() != PushStatusEnum.ONLINE.getCode()
                || article.getDeleted() != YesOrNoEnum.NO.getCode()) {
            log.warn("skip subscription event: experience {} is not publicly first-published", articleId);
            return;
        }
        events.insertEvent(articleId, meta.getCompanyId(), meta.getJobPositionId(),
                article.getUserId(), meta.getFirstPublishedAt());
    }
}
