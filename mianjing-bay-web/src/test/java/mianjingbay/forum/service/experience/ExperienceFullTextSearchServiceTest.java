package mianjingbay.forum.service.experience;

import com.fasterxml.jackson.databind.ObjectMapper;
import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;
import mianjingbay.forum.api.model.vo.experience.ExperienceCursorPageVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextReq;
import mianjingbay.forum.api.model.vo.experience.ExperienceFullTextResultVO;
import mianjingbay.forum.api.model.vo.experience.ExperienceListItemDTO;
import mianjingbay.forum.service.experience.search.ExperienceFullTextSearchService;
import mianjingbay.forum.service.experience.search.ExperienceSearchEsGateway;
import mianjingbay.forum.service.experience.service.ExperienceReadService;
import org.junit.jupiter.api.Test;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ExperienceFullTextSearchServiceTest {
    private final ExperienceSearchEsGateway gateway = mock(ExperienceSearchEsGateway.class);
    private final ExperienceReadService readService = mock(ExperienceReadService.class);
    private final ExperienceFullTextSearchService service =
            new ExperienceFullTextSearchService(gateway, readService, new ObjectMapper());

    @Test
    void disabledEsFallsBackToStructuredMysqlAndDoesNotClaimKeywordWorked() {
        when(gateway.enabled()).thenReturn(false);
        ExperienceListItemDTO card = card(1L, 2L);
        when(readService.search(any())).thenReturn(new ExperienceCursorPageVO(
                Collections.singletonList(card), 1, null, false, 10));
        ExperienceFullTextReq req = new ExperienceFullTextReq();
        req.setKeyword("Redis");

        ExperienceFullTextResultVO result = service.search(req);

        assertEquals("mysql", result.getSource());
        assertTrue(result.isDegraded());
        assertFalse(result.isKeywordApplied());
        assertEquals(1L, result.getTotal());
        assertTrue(result.getMessage().contains("关键词"));
    }

    @Test
    void highlightsAreDroppedWhenCurrentMysqlVersionIsNewerThanEs() throws Exception {
        when(gateway.enabled()).thenReturn(true);
        when(gateway.search(anyString())).thenReturn(new ObjectMapper().readValue(
                "{\"hits\":{\"total\":{\"value\":1},\"hits\":[{\"_score\":2.0,"
                        + "\"_source\":{\"articleId\":\"1\",\"businessVersion\":\"2\"},"
                        + "\"highlight\":{\"content\":[\"<em>Redis</em> stale\"]}}]}}", java.util.Map.class));
        when(readService.listPublicByIds(anyCollection())).thenReturn(Collections.singletonList(card(1L, 3L)));
        ExperienceFullTextReq req = new ExperienceFullTextReq();
        req.setKeyword("Redis");

        ExperienceFullTextResultVO result = service.search(req);

        assertEquals("elasticsearch", result.getSource());
        assertEquals(0L, result.getTotal());
        assertTrue(result.getList().isEmpty());
        verify(readService).listPublicByIds(anyCollection());
    }

    @Test
    void currentVersionReturnsSafeHighlightAndAggregationCounts() throws Exception {
        when(gateway.enabled()).thenReturn(true);
        when(gateway.search(anyString())).thenReturn(new ObjectMapper().readValue(
                "{\"hits\":{\"total\":{\"value\":1},\"hits\":[{\"_score\":2.0,"
                        + "\"_source\":{\"articleId\":\"1\",\"businessVersion\":\"3\"},"
                        + "\"highlight\":{\"title\":[\"<em>Redis</em> 面经\"]}}]}}", java.util.Map.class));
        ExperienceListItemDTO card = card(1L, 3L);
        card.setCompanyId(8L);
        card.setCompanyName("星河科技");
        card.setDifficulty(4);
        card.setOverallResult("passed");
        card.setOverallResultLabel("通过");
        when(readService.listPublicByIds(anyCollection())).thenReturn(Collections.singletonList(card));
        ExperienceFullTextReq req = new ExperienceFullTextReq();
        req.setKeyword("Redis");

        ExperienceFullTextResultVO result = service.search(req);

        assertEquals("elasticsearch", result.getSource());
        assertEquals(1L, result.getTotal());
        assertEquals("<em>Redis</em> 面经", result.getList().get(0).getHighlights().get(0).getFragment());
        assertEquals(1L, result.getAggregations().get("companies").get(0).getCount());
    }

    @Test
    void invalidDifficultyIsRejectedBeforeEsOrMysql() {
        ExperienceFullTextReq req = new ExperienceFullTextReq();
        req.setDifficulty(6);
        ForumException error = assertThrows(ForumException.class, () -> service.search(req));
        assertEquals(StatusEnum.ILLEGAL_ARGUMENTS_MIXED.getCode(), error.getStatus().getCode());
        verifyNoInteractions(gateway, readService);
    }

    private ExperienceListItemDTO card(Long id, Long version) {
        ExperienceListItemDTO card = new ExperienceListItemDTO();
        card.setArticleId(id);
        card.setVersion(version);
        card.setTitle("Redis 面经");
        card.setReadType(0);
        return card;
    }
}
