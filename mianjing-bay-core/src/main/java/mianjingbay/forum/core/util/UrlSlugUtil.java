package mianjingbay.forum.core.util;

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.HanyuPinyinVCharType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;
import org.apache.commons.lang3.StringUtils;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * URL Slug生成工具类
 * 用于将文章标题转换为SEO友好的URL标识
 *
 * @author Claude
 * @date 2025-11-10
 */
public class UrlSlugUtil {

    private static final Pattern NON_LATIN = Pattern.compile("[^\\w-]");
    private static final Pattern WHITESPACE = Pattern.compile("[\\s]");
    private static final Pattern DUPLICATE_DASH = Pattern.compile("-+");
    private static final Pattern ASCII_SEO_TOKEN = Pattern.compile("[a-z0-9]{2,}");
    public static final int MAX_SLUG_LENGTH = 100;

    /**
     * 生成URL友好的slug
     * 支持中文(转拼音)、英文、数字
     *
     * @param text 原始文本(通常是文章标题)
     * @return URL友好的slug字符串
     */
    public static String generateSlug(String text) {
        if (StringUtils.isBlank(text)) {
            return "";
        }

        // 1. 转小写
        String slug = text.toLowerCase(Locale.ENGLISH);

        slug = replaceKnownSeoTerms(slug);

        // 2. 移除特殊字符,保留中文、英文、数字、空格、连字符
        slug = slug.replaceAll("[^a-z0-9\\s\\-\\u4e00-\\u9fa5]", "");

        if (containsAsciiSeoToken(slug)) {
            slug = slug.replaceAll("[\\u4e00-\\u9fa5]+", " ");
        }

        // 3. 将中文转换为拼音
        slug = chineseToPinyin(slug);

        // 4. Unicode标准化
        slug = Normalizer.normalize(slug, Normalizer.Form.NFD);

        // 5. 移除非ASCII字符
        slug = NON_LATIN.matcher(slug).replaceAll("-");

        // 6. 将空白字符替换为连字符
        slug = WHITESPACE.matcher(slug).replaceAll("-");

        // 7. 移除重复的连字符
        slug = DUPLICATE_DASH.matcher(slug).replaceAll("-");

        // 8. 移除首尾的连字符
        slug = slug.replaceAll("^-+|-+$", "");

        // 9. 限制长度
        if (slug.length() > MAX_SLUG_LENGTH) {
            slug = slug.substring(0, MAX_SLUG_LENGTH);
            // 确保不在单词中间截断
            int lastDash = slug.lastIndexOf('-');
            if (lastDash > 0) {
                slug = slug.substring(0, lastDash);
            }
        }

        // 10. 如果最终结果为空,使用时间戳
        if (StringUtils.isBlank(slug)) {
            slug = "article-" + System.currentTimeMillis();
        }

        return slug;
    }

    private static String replaceKnownSeoTerms(String text) {
        return text
                .replace("派聪明", " paismart ")
                .replace("技术派", " paicoding ")
                .replace("派派工作流", " paiflow ")
                .replace("派派", " paiflow ");
    }

    private static boolean containsAsciiSeoToken(String text) {
        return ASCII_SEO_TOKEN.matcher(text).find();
    }

    /**
     * 将中文字符串转换为拼音
     *
     * @param chinese 包含中文的字符串
     * @return 转换后的拼音字符串
     */
    private static String chineseToPinyin(String chinese) {
        if (StringUtils.isBlank(chinese)) {
            return "";
        }

        StringBuilder pinyin = new StringBuilder();
        HanyuPinyinOutputFormat format = pinyinFormat();

        char[] chars = chinese.toCharArray();
        for (char c : chars) {
            if (Character.toString(c).matches("[\\u4e00-\\u9fa5]")) {
                // 是中文字符
                try {
                    String[] pinyinArray = PinyinHelper.toHanyuPinyinStringArray(c, format);
                    if (pinyinArray != null && pinyinArray.length > 0) {
                        pinyin.append(pinyinArray[0]);
                    } else {
                        pinyin.append(c);
                    }
                } catch (Exception e) {
                    // 转换失败,保留原字符
                    pinyin.append(c);
                }
            } else {
                // 非中文字符直接保留
                pinyin.append(c);
            }
        }

        return pinyin.toString();
    }

    /**
     * 生成文章 Slug 主体。中文保留无声调拼音，其他字符按词拆分。
     */
    public static String articleSlugBase(String title) {
        String text = Normalizer.normalize(StringUtils.defaultString(title), Normalizer.Form.NFKD)
                .toLowerCase(Locale.ROOT);
        HanyuPinyinOutputFormat format = pinyinFormat();
        StringBuilder words = new StringBuilder();
        for (int offset = 0; offset < text.length() && words.length() < MAX_SLUG_LENGTH; ) {
            int ch = text.codePointAt(offset);
            offset += Character.charCount(ch);
            if ((ch >= 'a' && ch <= 'z') || (ch >= '0' && ch <= '9')) {
                words.append((char) ch);
            } else if (Character.UnicodeScript.of(ch) == Character.UnicodeScript.HAN) {
                appendSeparator(words);
                if (Character.isBmpCodePoint(ch)) {
                    try {
                        String[] readings = PinyinHelper.toHanyuPinyinStringArray((char) ch, format);
                        if (readings != null && readings.length > 0) {
                            words.append(readings[0]);
                        }
                    } catch (BadHanyuPinyinOutputFormatCombination e) {
                        throw new IllegalStateException("Invalid article pinyin format", e);
                    }
                }
                appendSeparator(words);
            } else if (Character.getType(ch) != Character.NON_SPACING_MARK) {
                appendSeparator(words);
            }
        }
        String base = withSlugSuffix(words.toString(), "");
        if (base.isEmpty()) {
            return "article";
        }
        return StringUtils.isNumeric(base) ? withSlugSuffix("article-" + base, "") : base;
    }

    private static HanyuPinyinOutputFormat pinyinFormat() {
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
        format.setVCharType(HanyuPinyinVCharType.WITH_V);
        return format;
    }

    private static void appendSeparator(StringBuilder words) {
        if (words.length() > 0 && words.charAt(words.length() - 1) != '-') {
            words.append('-');
        }
    }

    public static String generateUniqueSlug(String title, Long articleId) {
        String base = articleSlugBase(title);
        return articleId == null ? base : withSlugSuffix(base, "-" + articleId);
    }

    public static String withSlugSuffix(String base, String suffix) {
        return StringUtils.stripEnd(StringUtils.left(base, MAX_SLUG_LENGTH - suffix.length()), "-") + suffix;
    }

    /**
     * 验证slug格式是否有效
     *
     * @param slug 要验证的slug
     * @return 是否有效
     */
    public static boolean isValidSlug(String slug) {
        if (StringUtils.isBlank(slug)) {
            return false;
        }
        // slug只能包含小写字母、数字和连字符
        return slug.matches("^[a-z0-9-]+$") && slug.length() <= MAX_SLUG_LENGTH;
    }

    /**
     * slug 能否作为文章的规范地址。纯数字会和 ID 形式的地址混淆，不采用。
     *
     * @param slug 文章的 urlSlug
     * @return 是否可作为规范地址
     */
    public static boolean isCanonicalSlug(String slug) {
        return isValidSlug(slug) && !StringUtils.isNumeric(slug);
    }

    /**
     * 文章的规范站内路径：有合法 slug 就用短地址，否则回退 ID 地址。
     *
     * <p>站内链接、sitemap、canonical 必须统一走这里。任何地方直接拼
     * {@code /article/detail/{id}}，都会让有 slug 的文章多吃一次 301，
     * 持续给 GSC 的「网页会自动重定向」桶供货。</p>
     *
     * @param slug      文章的 urlSlug，可为空
     * @param articleId 文章ID
     * @return 以 / 开头的站内路径
     */
    public static String articlePath(String slug, Long articleId) {
        return isCanonicalSlug(slug) ? "/" + slug : "/article/detail/" + articleId;
    }
}
