package mianjingbay.forum.service.experience.support;

import mianjingbay.forum.api.model.exception.ExceptionUtil;
import mianjingbay.forum.api.model.vo.constants.StatusEnum;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;

/** 游标只编码排序键，不承载权限或筛选状态；每次读取仍重新校验。 */
public final class ExperienceCursorCodec {
    private ExperienceCursorCodec() {
    }

    public static String encode(Date time, Long id) {
        String raw = time.getTime() + ":" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.US_ASCII));
    }

    public static Cursor decode(String value) {
        if (value == null || value.trim().isEmpty() || value.length() > 128) {
            throw invalid();
        }
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(value);
            String raw = new String(bytes, StandardCharsets.US_ASCII);
            String[] parts = raw.split(":", -1);
            if (parts.length != 2) {
                throw invalid();
            }
            long time = Long.parseLong(parts[0]);
            long id = Long.parseLong(parts[1]);
            if (time <= 0 || id <= 0) {
                throw invalid();
            }
            return new Cursor(new Date(time), id);
        } catch (IllegalArgumentException failure) {
            throw invalid();
        }
    }

    private static RuntimeException invalid() {
        return ExceptionUtil.of(StatusEnum.ILLEGAL_ARGUMENTS_MIXED, "游标无效，请重置分页或筛选条件后重试");
    }

    public static final class Cursor {
        private final Date time;
        private final Long id;

        private Cursor(Date time, Long id) {
            this.time = time;
            this.id = id;
        }

        public Date getTime() {
            return time;
        }

        public Long getId() {
            return id;
        }
    }
}
