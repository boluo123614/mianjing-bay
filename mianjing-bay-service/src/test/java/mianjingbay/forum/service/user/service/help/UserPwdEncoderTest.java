package mianjingbay.forum.service.user.service.help;

import mianjingbay.forum.service.user.repository.entity.UserDO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.DigestUtils;
import java.nio.charset.StandardCharsets;
import static org.junit.jupiter.api.Assertions.*;

class UserPwdEncoderTest {
    @Test
    void newHashesUseIndependentSaltsAndRejectInvalidInput() {
        UserPwdEncoder encoder = new UserPwdEncoder();
        String first = encoder.encPwd("sample-long-口令");
        assertNotEquals(first, encoder.encPwd("sample-long-口令"));
        assertTrue(first.length() <= 128);
        assertTrue(encoder.match("sample-long-口令", first));
        assertFalse(encoder.match("different", first));
        assertFalse(encoder.match("anything", "{pbkdf2-v1}oops"));
        assertFalse(encoder.match("", ""));
    }

    @Test
    void legacyVerificationSeparatesGeneratedAndActivelySetCredentials() {
        UserPwdEncoder encoder = new UserPwdEncoder();
        ReflectionTestUtils.setField(encoder, "salt", "fixture");
        ReflectionTestUtils.setField(encoder, "saltIndex", 3);
        UserDO user = new UserDO();
        user.setLoginType(2);
        user.setUserName("zsxq_123");
        user.setPassword(DigestUtils.md5DigestAsHex("abcfixturedef".getBytes(StandardCharsets.UTF_8)));
        assertTrue(encoder.match("abcdef", user.getPassword()));
        assertFalse(encoder.match("incorrect", user.getPassword()));
        assertTrue(encoder.disabledDefault(user, "zsxqp_123"));
        assertFalse(encoder.disabledDefault(user, "abcdef"));
    }
}
