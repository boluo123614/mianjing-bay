package mianjingbay.forum.service.experience;

import mianjingbay.forum.api.model.enums.PushStatusEnum;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.ExperienceMetaReq;
import mianjingbay.forum.api.model.vo.experience.ExperiencePostReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceRoundReq;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.service.ArticleWriteService;
import mianjingbay.forum.service.experience.repository.entity.CompanyDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.entity.ExperienceRoundDO;
import mianjingbay.forum.service.experience.repository.entity.JobPositionDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceRoundMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import mianjingbay.forum.service.experience.service.ExperienceWriteService;
import mianjingbay.forum.service.experience.service.ExperienceSearchOutboxService;
import mianjingbay.forum.service.experience.service.ExperiencePublishEventService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExperienceWriteServiceTest {
    private ArticleDao articleDao;
    private ArticleTagDao articleTagDao;
    private ArticleWriteService articleWriteService;
    private ExperienceMetaMapper metaMapper;
    private ExperienceRoundMapper roundMapper;
    private CompanyMapper companyMapper;
    private JobPositionMapper jobPositionMapper;
    private ExperienceWriteService service;
    private ExperienceSearchOutboxService outboxService;
    private ExperiencePublishEventService publishEventService;

    @BeforeEach
    void setUp() {
        articleDao = mock(ArticleDao.class);
        articleTagDao = mock(ArticleTagDao.class);
        articleWriteService = mock(ArticleWriteService.class);
        metaMapper = mock(ExperienceMetaMapper.class);
        roundMapper = mock(ExperienceRoundMapper.class);
        companyMapper = mock(CompanyMapper.class);
        jobPositionMapper = mock(JobPositionMapper.class);
        outboxService = mock(ExperienceSearchOutboxService.class);
        publishEventService = mock(ExperiencePublishEventService.class);
        service = new ExperienceWriteService(articleDao, articleTagDao, articleWriteService,
                metaMapper, roundMapper, companyMapper, jobPositionMapper, outboxService, publishEventService);
        CompanyDO company = new CompanyDO();
        company.setId(11L);
        company.setEnabled(1);
        when(metaMapper.activeCategory(1L)).thenReturn(1L);
        when(metaMapper.activeTags(Collections.singleton(2L))).thenReturn(Collections.singletonList(2L));
        when(companyMapper.selectById(11L)).thenReturn(company);
        JobPositionDO job = new JobPositionDO();
        job.setId(22L);
        job.setEnabled(1);
        when(jobPositionMapper.selectById(22L)).thenReturn(job);
    }

    @Test
    void newDraftStoresVersionOneAndComputesStageOrdersFromSubmissionOrder() {
        ExperiencePostReq req = request("save");
        req.setRounds(Arrays.asList(round("technical", "passed"), round("hr", null),
                round("technical", "rejected")));
        when(articleWriteService.saveExperienceArticle(req, 7L)).thenReturn(100L);
        ArticleDO stored = new ArticleDO();
        stored.setId(100L);
        stored.setStatus(PushStatusEnum.OFFLINE.getCode());
        when(articleDao.getById(100L)).thenReturn(stored);

        assertEquals(Long.valueOf(100L), service.save(req, 7L));

        ArgumentCaptor<ExperienceMetaDO> meta = ArgumentCaptor.forClass(ExperienceMetaDO.class);
        verify(metaMapper).insert(meta.capture());
        assertEquals(Long.valueOf(100L), meta.getValue().getArticleId());
        assertEquals(Long.valueOf(1L), meta.getValue().getVersion());
        assertNull(meta.getValue().getFirstPublishedAt());
        verify(metaMapper, never()).markFirstPublished(anyLong());
        verify(outboxService).enqueue(100L, 1L);

        ArgumentCaptor<ExperienceRoundDO> rounds = ArgumentCaptor.forClass(ExperienceRoundDO.class);
        verify(roundMapper, times(3)).insert(rounds.capture());
        List<ExperienceRoundDO> inserted = rounds.getAllValues();
        assertEquals(Arrays.asList(1, 2, 3), Arrays.asList(inserted.get(0).getDisplayOrder(),
                inserted.get(1).getDisplayOrder(), inserted.get(2).getDisplayOrder()));
        assertEquals(Arrays.asList(1, 1, 2), Arrays.asList(inserted.get(0).getStageOrder(),
                inserted.get(1).getStageOrder(), inserted.get(2).getStageOrder()));
        assertEquals("hr", inserted.get(1).getStageCode());
        assertNull(inserted.get(1).getRoundResult());
        for (ExperienceRoundDO row : inserted) {
            assertEquals(Long.valueOf(100L), row.getArticleId());
        }
    }

    @Test
    void trustedDirectPublishMarksFirstPublishedInSameServiceCall() {
        ExperiencePostReq req = request("post");
        when(articleWriteService.saveExperienceArticle(req, 7L)).thenReturn(101L);
        ArticleDO stored = new ArticleDO();
        stored.setId(101L);
        stored.setStatus(PushStatusEnum.ONLINE.getCode());
        when(articleDao.getById(101L)).thenReturn(stored);

        assertEquals(Long.valueOf(101L), service.save(req, 7L));
        verify(metaMapper).markFirstPublished(101L);
    }

    @Test
    void invalidDifficultyFailsBeforeAnyArticleOrMetadataWrite() {
        ExperiencePostReq req = request("save");
        req.getExperience().setDifficulty(6);
        ForumException exception = assertThrows(ForumException.class, () -> service.save(req, 7L));
        assertEquals(StatusEnum.ILLEGAL_ARGUMENTS_MIXED.getCode(), exception.getStatus().getCode());
        verifyNoInteractions(articleWriteService, metaMapper, roundMapper);
    }

    @Test
    void staleExpectedVersionFailsAfterLockingWithoutWriting() {
        ExperiencePostReq req = request("save");
        req.setArticleId(102L);
        req.setExpectedVersion(4L);
        ArticleDO stored = new ArticleDO();
        stored.setId(102L);
        stored.setUserId(7L);
        stored.setDeleted(0);
        when(articleDao.getByIdForUpdate(102L)).thenReturn(stored);
        ExperienceMetaDO meta = new ExperienceMetaDO();
        meta.setArticleId(102L);
        meta.setVersion(5L);
        when(metaMapper.selectForUpdate(102L)).thenReturn(meta);

        ForumException exception = assertThrows(ForumException.class, () -> service.save(req, 7L));
        assertEquals(StatusEnum.EXPERIENCE_VERSION_CONFLICT.getCode(), exception.getStatus().getCode());
        verify(articleWriteService, never()).saveExperienceArticle(any(), anyLong());
        verify(metaMapper, never()).updateFieldsAndIncrementVersion(any());
        verifyNoInteractions(roundMapper);
    }

    @Test
    void anotherAuthorsArticleCannotBeEdited() {
        ExperiencePostReq req = request("save");
        req.setArticleId(103L);
        req.setExpectedVersion(1L);
        ArticleDO stored = new ArticleDO();
        stored.setId(103L);
        stored.setUserId(8L);
        stored.setDeleted(0);
        when(articleDao.getByIdForUpdate(103L)).thenReturn(stored);
        ForumException exception = assertThrows(ForumException.class, () -> service.save(req, 7L));
        assertTrue(exception.getStatus().getCode() == StatusEnum.FORBID_ERROR_MIXED.getCode());
        verify(articleWriteService, never()).saveExperienceArticle(any(), any());
        verifyNoInteractions(metaMapper, roundMapper);
    }

    @Test
    void missingDictionaryCannotReachArticleOrEvents() {
        ExperiencePostReq req = request("post");
        req.setCategoryId(999L);
        assertThrows(ForumException.class, () -> service.save(req, 7L));
        req.setCategoryId(1L);
        req.setTagIds(new HashSet<>(Collections.singleton(999L)));
        assertThrows(ForumException.class, () -> service.save(req, 7L));
        verifyNoInteractions(articleWriteService, outboxService, publishEventService);
    }

    private ExperiencePostReq request(String action) {
        ExperiencePostReq req = new ExperiencePostReq();
        req.setTitle("Java 后端秋招面经");
        req.setContent("Synthetic body for unit test");
        req.setCategoryId(1L);
        req.setTagIds(new HashSet<>(Collections.singletonList(2L)));
        req.setArticleType("BLOG");
        req.setSource(2);
        req.setActionType(action);
        ExperienceMetaReq meta = new ExperienceMetaReq();
        meta.setCompanyId(11L);
        meta.setJobPositionId(22L);
        meta.setRecruitType("campus");
        meta.setBatchYear(2027);
        meta.setSeason("fall");
        meta.setOverallResult("passed");
        meta.setDifficulty(4);
        req.setExperience(meta);
        req.setRounds(Collections.singletonList(round("technical", "passed")));
        return req;
    }

    private ExperienceRoundReq round(String stage, String result) {
        ExperienceRoundReq round = new ExperienceRoundReq();
        round.setStageCode(stage);
        round.setRoundResult(result);
        return round;
    }
}
