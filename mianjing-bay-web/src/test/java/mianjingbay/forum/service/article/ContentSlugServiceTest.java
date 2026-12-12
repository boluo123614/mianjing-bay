package mianjingbay.forum.service.article;

import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.service.article.repository.dao.ArticleDao;
import mianjingbay.forum.service.article.repository.dao.ColumnDao;
import mianjingbay.forum.service.article.repository.entity.ArticleDO;
import mianjingbay.forum.service.article.repository.mapper.ContentSlugMapper;
import mianjingbay.forum.service.article.service.ContentSlugService;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ContentSlugServiceTest {
    private final ArticleDao articles = mock(ArticleDao.class);
    private final ColumnDao columns = mock(ColumnDao.class);
    private final ContentSlugMapper claims = mock(ContentSlugMapper.class);
    private final ContentSlugService service = new ContentSlugService(articles, columns, claims);

    @Test
    void formatsManualSlugAndRejectsReservedOrMalformedAddresses() {
        for (String invalid : new String[]{"Search", "readme", "notify", "123", "-bad", "bad--slug", "bad/slug", "bad-"}) {
            assertThatThrownBy(() -> service.assignArticleSlug(article(), invalid))
                    .isInstanceOfSatisfying(ForumException.class,
                            e -> assertThat(e.getStatus().getMsg()).contains("保留地址"));
        }
        verifyNoInteractions(claims);
        when(claims.insertClaim("my-title", "article", 42L)).thenReturn(1);
        when(articles.updateById(any())).thenReturn(true);
        assertThat(service.assignArticleSlug(article(), "  My-Title  ")).isEqualTo("my-title");
        assertThat(service.suggestArticleSlug("Search", null)).isEqualTo("article-search");
    }

    @Test
    void rejectsManualSlugOccupiedByLegacyArticleOrColumn() {
        when(articles.existsHistoricalSlug("old-article")).thenReturn(true);
        when(columns.existsUrlSlug("existing-column", null)).thenReturn(true);
        for (String collision : new String[]{"old-article", "existing-column"}) {
            assertThatThrownBy(() -> service.assignArticleSlug(article(), collision))
                    .isInstanceOfSatisfying(ForumException.class,
                            e -> assertThat(e.getStatus().getMsg()).contains("已被占用"));
        }
        verifyNoInteractions(claims);
    }

    @Test
    void handlesDatabaseCollisionDifferentlyForManualAndAutomaticAllocation() {
        when(claims.insertClaim("manual-title", "article", 42L))
                .thenThrow(new DuplicateKeyException("simulated database conflict"));
        assertThatThrownBy(() -> service.assignArticleSlug(article(), "manual-title"))
                .isInstanceOfSatisfying(ForumException.class,
                        e -> assertThat(e.getStatus().getMsg()).contains("已被占用"));

        when(claims.insertClaim("local-title-42", "article", 42L))
                .thenThrow(new DuplicateKeyException("simulated database conflict"));
        when(claims.insertClaim("local-title-42-2", "article", 42L)).thenReturn(1);
        when(articles.updateById(any())).thenReturn(true);
        assertThat(service.assignArticleSlug(article(), null)).isEqualTo("local-title-42-2");
        verify(claims).insertClaim("local-title-42-2", "article", 42L);
    }

    @Test
    void preservesExistingSlugsAndLegacyNumericUrlsDuringRoutineEdits() {
        service.requireUnchangedArticleSlug("legacy-root", null);
        service.requireUnchangedArticleSlug("legacy-root", " ");
        service.requireUnchangedArticleSlug("legacy-root", "LEGACY-ROOT");
        service.requireUnchangedArticleSlug("", null);
        assertThatThrownBy(() -> service.requireUnchangedArticleSlug("", "new-name"))
                .isInstanceOf(ForumException.class);
        assertThatThrownBy(() -> service.requireUnchangedArticleSlug("legacy-root", "new-name"))
                .isInstanceOf(ForumException.class);
        verifyNoInteractions(claims);
    }

    private ArticleDO article() {
        ArticleDO article = new ArticleDO();
        article.setId(42L);
        article.setTitle("Local Title");
        return article;
    }
}
