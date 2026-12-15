package mianjingbay.forum.service.experience.support;

import java.text.Normalizer;

/** 公司名与岗位名共用的确定性归一化：NFKC、Unicode 小写并折叠空白。 */
public final class ExperienceNameNormalizer {
    private ExperienceNameNormalizer() {
    }

    public static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String compatible = Normalizer.normalize(input.trim(), Normalizer.Form.NFKC);
        StringBuilder out = new StringBuilder(compatible.length());
        boolean pendingSpace = false;
        for (int i = 0; i < compatible.length(); ) {
            int codePoint = compatible.codePointAt(i);
            i += Character.charCount(codePoint);
            if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                pendingSpace = out.length() > 0;
                continue;
            }
            if (pendingSpace) {
                out.append(' ');
                pendingSpace = false;
            }
            out.appendCodePoint(Character.toLowerCase(codePoint));
        }
        return out.toString();
    }
}
