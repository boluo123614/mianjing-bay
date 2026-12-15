package mianjingbay.forum.service.experience;

import mianjingbay.forum.api.model.exception.ForumException;
import mianjingbay.forum.service.experience.support.ExperienceCursorCodec;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExperienceCursorCodecTest {
    @Test
    void keepsMillisecondsAndIdTieBreaker() {
        Date time = new Date(1765764000123L);
        ExperienceCursorCodec.Cursor cursor = ExperienceCursorCodec.decode(ExperienceCursorCodec.encode(time, 42L));
        assertEquals(time.getTime(), cursor.getTime().getTime());
        assertEquals(Long.valueOf(42L), cursor.getId());
    }

    @Test
    void rejectsMalformedOrNonPositiveCursors() {
        String zeroId = Base64.getUrlEncoder().withoutPadding()
                .encodeToString("1765764000000:0".getBytes(StandardCharsets.US_ASCII));
        for (String invalid : new String[]{"", "not-base64!", zeroId, "MTIz", "LTU6MQ"}) {
            assertThrows(ForumException.class, () -> ExperienceCursorCodec.decode(invalid));
        }
    }
}
