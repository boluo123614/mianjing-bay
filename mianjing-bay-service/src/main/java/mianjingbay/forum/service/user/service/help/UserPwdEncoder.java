package mianjingbay.forum.service.user.service.help;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import mianjingbay.forum.service.user.repository.entity.UserDO;
import mianjingbay.forum.api.model.enums.user.LoginTypeEnum;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;

@Component
public class UserPwdEncoder {
    private static final String PREFIX = "{pbkdf2-v1}";
    private final Pbkdf2PasswordEncoder encoder = new Pbkdf2PasswordEncoder("", 16, 600000, 256);

    public UserPwdEncoder() {
        encoder.setAlgorithm(Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    }

    // 仅供旧账号验证。全部升级前不能轮换此配置。
    @Value("${security.salt}")
    private String salt;
    @Value("${security.salt-index}")
    private Integer saltIndex;

    public boolean legacy(String hash) {
        return hash != null && hash.matches("[a-f0-9]{32}");
    }

    public boolean disabledDefault(UserDO user, String input) {
        if (!legacy(user.getPassword())) return false;
        String name = user.getUserName();
        return ("paicoding".equals(input) && !Integer.valueOf(LoginTypeEnum.USER_PWD.getType()).equals(user.getLoginType()))
                || (Integer.valueOf(LoginTypeEnum.ZSXQ.getType()).equals(user.getLoginType())
                && name != null && name.startsWith("zsxq_") && ("zsxqp_" + name.substring(5)).equals(input));
    }

    public boolean match(String plainPwd, String hash) {
        if (plainPwd == null || plainPwd.isEmpty() || hash == null) return false;
        if (hash.startsWith(PREFIX)) {
            String encoded = hash.substring(PREFIX.length());
            return encoded.matches("[a-f0-9]{96}") && encoder.matches(plainPwd, encoded);
        }
        if (!legacy(hash)) return false;
        int pos = Math.min(saltIndex, plainPwd.length());
        String salted = plainPwd.substring(0, pos) + salt + plainPwd.substring(pos);
        String digest = DigestUtils.md5DigestAsHex(salted.getBytes(StandardCharsets.UTF_8));
        return MessageDigest.isEqual(hash.getBytes(StandardCharsets.US_ASCII), digest.getBytes(StandardCharsets.US_ASCII));
    }

    public String encPwd(String plainPwd) {
        return PREFIX + encoder.encode(plainPwd);
    }
}
