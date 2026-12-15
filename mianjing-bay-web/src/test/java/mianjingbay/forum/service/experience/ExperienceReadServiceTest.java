package mianjingbay.forum.service.experience;

import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.article.dto.TagDTO;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.ExperienceCursorPageVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceDetailDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.api.model.vo.experience.ExperienceSearchReq;
import mianjingbay.forum.core.senstive.SensitiveService;
import mianjingbay.forum.service.article.repository.dao.ArticleTagDao;
import mianjingbay.forum.service.experience.repository.entity.ExperienceMetaDO;
import mianjingbay.forum.service.experience.repository.mapper.CompanyMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceMetaMapper;
import mianjingbay.forum.service.experience.repository.mapper.ExperienceRoundMapper;
import mianjingbay.forum.service.experience.repository.mapper.JobPositionMapper;
import mianjingbay.forum.service.experience.service.CompanyService;
import mianjingbay.forum.service.experience.service.ExperienceReadService;
import mianjingbay.forum.service.experience.service.JobPositionService;
import mianjingbay.forum.service.sensitive.service.SensitiveBypassService;
import mianjingbay.forum.service.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExperienceReadServiceTest {
    private ExperienceMetaMapper metaMapper;
    private ExperienceRoundMapper roundMapper;
    private CompanyMapper companyMapper;
    private JobPositionMapper jobPositionMapper;
    private ArticleTagDao articleTagDao;
    private UserService userService;
    private SensitiveBypassService bypassService;
    private ExperienceReadService service;

    @BeforeEach
    void setUp() {
        metaMapper = mock(ExperienceMetaMapper.class);
        roundMapper = mock(ExperienceRoundMapper.class);
        companyMapper = mock(CompanyMapper.class);
        jobPositionMapper = mock(JobPositionMapper.class);
        articleTagDao = mock(ArticleTagDao.class);
        userService = mock(UserService.class);
        bypassService = mock(SensitiveBypassService.class);
        service = new ExperienceReadService(metaMapper, roundMapper, companyMapper, jobPositionMapper,
                mock(CompanyService.class), mock(JobPositionService.class), articleTagDao, userService,
                mock(SensitiveService.class), bypassService);
    }

    @Test
    void invalidDifficultyIsRejectedBeforeMapperQuery() {
        ExperienceSearchReq req = new ExperienceSearchReq();
        req.setDifficulty(6);
        ForumException exception = assertThrows(ForumException.class, () -> service.search(req));
        assertEquals(StatusEnum.ILLEGAL_ARGUMENTS_MIXED.getCode(), exception.getStatus().getCode());
        verifyNoInteractions(metaMapper);
    }

    @Test
    void fetchesOneExtraRowAndReturnsStableCursorWithoutLeakingThirdRow() {
        ExperienceSearchReq req = new ExperienceSearchReq();
        req.setSize(2);
        Date time = new Date(1765764000000L);
        ExperienceListItemDTO first = card(31L, time);
        ExperienceListItemDTO second = card(30L, time);
        ExperienceListItemDTO extra = card(29L, time);
        when(metaMapper.listPublic(any(), isNull(), isNull(), eq(3))).thenReturn(Arrays.asList(first, second, extra));
        when(metaMapper.countPublic(any())).thenReturn(5L);
        when(userService.batchQueryBasicUserInfo(anyCollection())).thenReturn(Collections.emptyList());
        when(articleTagDao.queryArticleTagDetails(anyCollection())).thenReturn(Collections.emptyList());
        when(roundMapper.selectList(any())).thenReturn(Collections.emptyList());
        when(bypassService.shouldBypassByUserId(anyLong())).thenReturn(true);

        ExperienceCursorPageVO page = service.search(req);

        assertEquals(5L, page.getTotal());
        assertEquals(2, page.getList().size());
        assertEquals(Long.valueOf(31L), page.getList().get(0).getArticleId());
        assertEquals(Long.valueOf(30L), page.getList().get(1).getArticleId());
        assertTrue(page.isHasMore());
        assertNotNull(page.getNextCursor());
        verify(metaMapper).listPublic(any(), isNull(), isNull(), eq(3));
    }

    @Test
    void draftDetailWithUnsetDimensionsNeverLooksUpNullIds() {
        ExperienceMetaDO meta = new ExperienceMetaDO();
        meta.setArticleId(41L);
        meta.setVersion(1L);
        when(metaMapper.selectById(41L)).thenReturn(meta);
        when(roundMapper.selectList(any())).thenReturn(Collections.emptyList());

        ExperienceDetailDTO detail = service.queryDetail(41L);

        assertEquals(Long.valueOf(41L), detail.getMeta().getArticleId());
        assertEquals(Long.valueOf(1L), detail.getMeta().getVersion());
        assertFalse(detail.getMeta().getCompanyEnabled() == Boolean.TRUE);
        assertTrue(detail.getRounds().isEmpty());
        verify(companyMapper, never()).selectById(any());
        verify(jobPositionMapper, never()).selectById(any());
    }

    private ExperienceListItemDTO card(Long id, Date time) {
        ExperienceListItemDTO row = new ExperienceListItemDTO();
        row.setArticleId(id);
        row.setAuthorId(7L);
        row.setTitle("Title " + id);
        row.setFirstPublishedAt(time);
        row.setUpdatedAt(time);
        row.setReadType(0);
        return row;
    }
}
