package mianjingbay.forum.service.article;

import mianjingbay.forum.api.model.vo.PageParam;
import mianjingbay.forum.service.article.service.search.ArticleSearchResult;
import mianjingbay.forum.service.article.service.search.ArticleSearchService;
import java.util.Collections;
import mianjingbay.forum.api.model.context.ReqInfoContext;
import mianjingbay.forum.api.model.enums.ArticleEventEnum;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.article.dto.ArticleDTO;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnArticleDO;
import mianjingbay.forum.service.article.repository.entity.ColumnInfoDO;
import mianjingbay.forum.service.article.service.ArticleAccess;
import mianjingbay.forum.service.article.service.ArticleLifecycle;
import mianjingbay.forum.service.article.service.ArticlePayService;
import mianjingbay.forum.service.article.service.impl.ArticleReadServiceImpl;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ArticlePolicyTest {
    private final ColumnArticleDao chapters = mock(ColumnArticleDao.class);
    private final ColumnDao columns = mock(ColumnDao.class);
    private final ArticlePayService payments = mock(ArticlePayService.class);
    private final ArticleAccess.PreviewSettings settings = mock(ArticleAccess.PreviewSettings.class);
    private final ArticleAccess access = new ArticleAccess(chapters, columns, payments, settings);
    private final ArticleDO article = new ArticleDO();

    @BeforeEach
    void init() {
        article.setId(8L);
        article.setUserId(9L);
        article.setDeleted(0);
        article.setReadType(0);
        article.setStatus(1);
    }

    @AfterEach
    void clear() {
        ReqInfoContext.clear();
    }

    private void viewer(long id) {
        ReqInfoContext.ReqInfo request = new ReqInfoContext.ReqInfo();
        request.setUserId(id);
        ReqInfoContext.addReqInfo(request);
    }

    @Test
    void firstApprovalAndSubsequentTransitions() {
        article.setPublishedOnce(false);
        assertEquals(ArticleEventEnum.ONLINE, ArticleLifecycle.transition(article, 2));
        assertEquals(ArticleEventEnum.UPDATED, ArticleLifecycle.transition(article, 1));
        article.setStatus(2);
        assertEquals(ArticleEventEnum.REVIEW, ArticleLifecycle.transition(article, 1));
        article.setStatus(0);
        assertEquals(ArticleEventEnum.OFFLINE, ArticleLifecycle.transition(article, 2));
        article.setStatus(1);
        assertEquals(ArticleEventEnum.REPUBLISHED, ArticleLifecycle.transition(article, 0));
    }

    @Test
    void legacyOfflineUnknownAndManagedRequireReview() {
        article.setStatus(0);
        assertTrue(ArticleLifecycle.requiresReview(article));
        article.setReviewRequired(false);
        assertFalse(ArticleLifecycle.requiresReview(article));
        article.setReviewRequired(true);
        assertTrue(ArticleLifecycle.requiresReview(article));
        article.setStatus(1);
        assertEquals(ArticleEventEnum.REPUBLISHED, ArticleLifecycle.transition(article, 2));
        assertFalse(ArticleLifecycle.requiresReview(article));
    }

    @Test
    void onlyAuthorCanPreviewAndNeverAfterDeletion() {
        for (int status : new int[]{0, 2}) {
            article.setStatus(status);
            viewer(1);
            assertNull(access.decide(article, false));
            viewer(9);
            assertTrue(access.decide(article, false).full());
            assertNull(access.decide(article, true));
        }
        article.setDeleted(1);
        assertNull(access.decide(article, false));
    }

    @Test
    void overlappingChaptersAndPayment() {
        ColumnArticleDO first = new ColumnArticleDO();
        first.setColumnId(11L);
        first.setReadType(1);
        ColumnArticleDO second = new ColumnArticleDO();
        second.setColumnId(12L);
        second.setPreviewPercent(10);
        ColumnInfoDO column = new ColumnInfoDO();
        column.setState(1);
        column.setType(3);
        when(columns.getById(anyLong())).thenReturn(column);
        when(chapters.listByArticleId(8L)).thenReturn(Arrays.asList(first, second));
        viewer(2);
        article.setReadType(4);
        when(settings.getNeedPayArticleReadCount()).thenReturn("75%");
        ArticleDTO dto = new ArticleDTO();
        dto.setContent("12345678901234567890");
        dto.setSummary("private");
        access.decide(article, false).apply(dto);
        assertNull(dto.getSummary());
        assertFalse(dto.getContent().contains("1234"));
        when(payments.hasPayed(8L, 2L)).thenReturn(true);
        assertTrue(access.decide(article, false).full());
        assertFalse(access.decide(article, true).full());
        column.setState(0);
        assertNull(access.decide(article, false));
    }

    @Test
    void missingPreviewConfigDoesNotReleaseBody() {
        article.setReadType(1);
        ArticleDTO dto = new ArticleDTO();
        dto.setContent("private");
        access.decide(article, false).apply(dto);
        assertEquals("", dto.getContent());
        viewer(2);
        assertTrue(access.decide(article, false).full());
    }

    @Test
    void staleIndexIdsAndHighlightsAreNeverReturnedWithoutPublishedRow() {
        ArticleReadServiceImpl service = new ArticleReadServiceImpl();
        ArticleDao dao = mock(ArticleDao.class);
        ArticleSearchService search = mock(ArticleSearchService.class);
        ReflectionTestUtils.setField(service, "articleDao", dao);
        ReflectionTestUtils.setField(service, "articleSearchService", search);
        ArticleSearchResult hit = new ArticleSearchResult();
        hit.setArticleIds(Collections.singletonList(8L));
        hit.setHighlights(Collections.singletonMap(8L, "private old text"));
        PageParam page = PageParam.newPageInstance();
        when(search.searchOnlineArticleIds("old", page)).thenReturn(hit);
        when(dao.listPublished(hit.getArticleIds())).thenReturn(Collections.emptyList());
        assertTrue(service.queryArticlesBySearchKey("old", page).getList().isEmpty());
        verify(dao).listPublished(hit.getArticleIds());
    }

    @Test
    void aiCannotBorrowAuthorPrivilegesOrReadUnpublishedText() {
        ArticleDao dao = mock(ArticleDao.class);
        when(dao.getById(8L)).thenReturn(article);
        ArticleReadServiceImpl service = new ArticleReadServiceImpl();
        ReflectionTestUtils.setField(service, "articleDao", dao);
        ReflectionTestUtils.setField(service, "access", access);
        viewer(9);
        for (int type : new int[]{1, 3, 4}) {
            article.setReadType(type);
            assertThrows(ForumException.class, () -> service.queryArticleContentForAI(8L));
        }
        article.setReadType(0);
        article.setStatus(2);
        assertThrows(ForumException.class, () -> service.requireInteraction(8L));
        assertThrows(ForumException.class, () -> service.queryArticleContentForAI(8L));
        verify(dao, never()).findLatestDetail(anyLong());
    }
}
