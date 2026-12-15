package mianjingbay.forum.service.experience.search;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.enums.YesOrNoEnum;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ArticleDetailDO;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceRoundDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceRoundMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/** Builds the only ES document shape. Hidden states carry version and no article text or dimensions. */
@Component
public class ExperienceSearchDocumentBuilder {
    private final ExperienceMetaMapper metaMapper;
    private final ExperienceRoundMapper roundMapper;
    private final CompanyMapper companyMapper;
    private final JobPositionMapper jobPositionMapper;
    private final ArticleDao articleDao;
    private final ArticleTagDao articleTagDao;

    public ExperienceSearchDocumentBuilder(ExperienceMetaMapper metaMapper, ExperienceRoundMapper roundMapper,
                                           CompanyMapper companyMapper, JobPositionMapper jobPositionMapper,
                                           ArticleDao articleDao, ArticleTagDao articleTagDao) {
        this.metaMapper = metaMapper;
        this.roundMapper = roundMapper;
        this.companyMapper = companyMapper;
        this.jobPositionMapper = jobPositionMapper;
        this.articleDao = articleDao;
        this.articleTagDao = articleTagDao;
    }

    public ExperienceSearchDocument build(Long articleId) {
        ExperienceMetaDO meta = metaMapper.selectById(articleId);
        if (meta == null) {
            return null;
        }
        ExperienceSearchDocument document = hidden(articleId, meta.getVersion());
        ArticleDO article = articleDao.getById(articleId);
        boolean online = article != null && Objects.equals(article.getDeleted(), YesOrNoEnum.NO.getCode())
                && Objects.equals(article.getStatus(), PushStatusEnum.ONLINE.getCode())
                && meta.getFirstPublishedAt() != null;
        if (!online || articleDao.listPublished(Collections.singletonList(articleId)).isEmpty()) {
            return document;
        }
        document.setPublicVisible(true);
        document.setTitle(article.getTitle());
        document.setShortTitle(article.getShortTitle());
        document.setSummary(article.getSummary());
        document.setUrlSlug(article.getUrlSlug());
        document.setAuthorId(article.getUserId());
        document.setFirstPublishedAt(meta.getFirstPublishedAt().getTime());
        ArticleDetailDO detail = articleDao.findLatestDetail(articleId);
        document.setContent(detail == null ? "" : detail.getContent());
        document.setCompanyId(meta.getCompanyId());
        CompanyDO company = meta.getCompanyId() == null ? null : companyMapper.selectById(meta.getCompanyId());
        document.setCompanyName(company == null ? null : company.getCompanyName());
        document.setJobPositionId(meta.getJobPositionId());
        JobPositionDO position = meta.getJobPositionId() == null ? null : jobPositionMapper.selectById(meta.getJobPositionId());
        document.setJobPositionName(position == null ? null : position.getPositionName());
        document.setJobCategoryCode(position == null ? null : position.getCategoryCode());
        document.setRecruitType(meta.getRecruitType());
        document.setBatchYear(meta.getBatchYear());
        document.setSeason(meta.getSeason());
        document.setOverallResult(meta.getOverallResult());
        document.setDifficulty(meta.getDifficulty());
        List<String> tags = new ArrayList<>();
        for (TagDTO tag : articleTagDao.queryArticleTagDetails(articleId)) {
            if (tag.getTag() != null) {
                tags.add(tag.getTag());
            }
        }
        document.setTags(tags);
        List<ExperienceRoundDO> rows = roundMapper.selectList(Wrappers.<ExperienceRoundDO>lambdaQuery()
                .eq(ExperienceRoundDO::getArticleId, articleId)
                .orderByAsc(ExperienceRoundDO::getDisplayOrder));
        List<ExperienceSearchDocument.Round> rounds = new ArrayList<>();
        for (ExperienceRoundDO row : rows) {
            ExperienceSearchDocument.Round round = new ExperienceSearchDocument.Round();
            round.setStageCode(row.getStageCode());
            round.setStageOrder(row.getStageOrder());
            round.setRoundResult(row.getRoundResult());
            rounds.add(round);
        }
        document.setRounds(rounds);
        return document;
    }

    public ExperienceSearchDocument hidden(Long articleId, long version) {
        ExperienceSearchDocument document = new ExperienceSearchDocument();
        document.setArticleId(articleId);
        document.setBusinessVersion(version);
        document.setPublicVisible(false);
        return document;
    }
}
