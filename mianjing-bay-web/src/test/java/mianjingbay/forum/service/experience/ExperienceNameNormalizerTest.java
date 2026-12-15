package mianjingbay.forum.service.experience;

import mianjingbay.forum.service.experience.support.ExperienceNameNormalizer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExperienceNameNormalizerTest {
    @Test
    void normalizesWidthCaseAndUnicodeWhitespaceDeterministically() {
        assertEquals("acme 科技", ExperienceNameNormalizer.normalize("  ＡＣＭＥ　科技  "));
        assertEquals("星河 科技", ExperienceNameNormalizer.normalize("星河\t\n科技"));
        assertEquals("java 后端", ExperienceNameNormalizer.normalize("Java\u00A0后端"));
    }

    @Test
    void blankAndNullBecomeEmpty() {
        assertEquals("", ExperienceNameNormalizer.normalize(null));
        assertEquals("", ExperienceNameNormalizer.normalize(" \t　 "));
    }
}
