package mianjingbay.forum.service.user.service.help;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.regex.Pattern;

@Component
public class InviteCodeGenerator {
    static final String ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";
    static final int RANDOM_LENGTH = 13;

    private static final Pattern FORMAT = Pattern.compile("R[" + ALPHABET + "]{" + RANDOM_LENGTH + "}");

    private final SecureRandom random = new SecureRandom();

    public static boolean hasRandomFormat(String code) {
        return code != null && FORMAT.matcher(code).matches();
    }

    public String generate() {
        // R distinguishes these codes from historical hex codes. 13 base-32 symbols carry 65 random bits.
        StringBuilder code = new StringBuilder(1 + RANDOM_LENGTH).append('R');
        for (int i = 0; i < RANDOM_LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
