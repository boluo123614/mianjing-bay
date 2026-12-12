package mianjingbay.forum.core.util;

import mianjingbay.forum.web.hook.filter.ReqRecordFilter;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

class ArticleLocalSlugTest {
    @Test
    void transliteratesChineseAndPreservesBothPartsOfMixedTitles() {
        assertThat(UrlSlugUtil.generateUniqueSlug("面经湾", 42L)).isEqualTo("mian-jing-wan-42");
        assertThat(UrlSlugUtil.generateUniqueSlug("Java 面试 2026", 42L)).isEqualTo("java-mian-shi-2026-42");
    }

    @Test
    void normalizesEnglishAccentsAndSeparatesPunctuationAndSpaces() {
        assertThat(UrlSlugUtil.generateUniqueSlug("  Café; Foo_Bar／API!? ", 8L)).isEqualTo("cafe-foo-bar-api-8");
        assertThat(UrlSlugUtil.generateUniqueSlug("C++ → Rust 🦀", 9L)).isEqualTo("c-rust-9");
    }

    @Test
    void usesTheArticleIdForEmptyOrSymbolOnlyTitles() {
        assertThat(UrlSlugUtil.generateUniqueSlug(null, 11L)).isEqualTo("article-11");
        assertThat(UrlSlugUtil.generateUniqueSlug(" \t ", 12L)).isEqualTo("article-12");
        assertThat(UrlSlugUtil.generateUniqueSlug("🚀？！", 13L)).isEqualTo("article-13");
        assertThat(UrlSlugUtil.generateUniqueSlug("２０２６", 14L)).isEqualTo("article-2026-14");
    }

    @Test
    void preservesTheEntireIdWithinTheExistingCanonicalLength() {
        String title = String.join("", Collections.nCopies(1000, "面试A "));
        String slug = UrlSlugUtil.generateUniqueSlug(title, Long.MAX_VALUE);
        assertThat(slug).hasSizeLessThanOrEqualTo(UrlSlugUtil.MAX_SLUG_LENGTH)
                .endsWith("-" + Long.MAX_VALUE).doesNotContain("--").matches("[a-z0-9]+(?:-[a-z0-9]+)*");
    }

    @Test
    void equalTitlesWithDifferentAllocatedIdsStayUniqueWhenGeneratedConcurrently() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<String>> calls = new ArrayList<>();
            for (long i = 1; i <= 80; i++) {
                long id = i;
                calls.add(() -> UrlSlugUtil.generateUniqueSlug("同一个标题 Java", id));
            }
            Set<String> slugs = new HashSet<>();
            for (Future<String> result : pool.invokeAll(calls)) {
                slugs.add(result.get());
            }
            assertThat(slugs).hasSize(80).contains("tong-yi-ge-biao-ti-java-80");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void shortAddressesEndingWithAssetLettersStillUseTheRequestContext() {
        ReqRecordFilter filter = new ReqRecordFilter();
        assertThat((Boolean) ReflectionTestUtils.invokeMethod(filter, "isStaticURI",
                new MockHttpServletRequest("GET", "/learn-nodejs"))).isFalse();
        assertThat((Boolean) ReflectionTestUtils.invokeMethod(filter, "isStaticURI",
                new MockHttpServletRequest("GET", "/js/learn.js"))).isTrue();
    }
}
