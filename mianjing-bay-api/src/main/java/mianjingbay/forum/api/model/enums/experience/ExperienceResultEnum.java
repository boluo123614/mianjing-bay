package mianjingbay.forum.api.model.enums.experience;

import lombok.Getter;

@Getter
public enum ExperienceResultEnum {
    IN_PROGRESS("in_progress", "进行中"),
    PASSED("passed", "通过"),
    REJECTED("rejected", "未通过"),
    WITHDRAWN("withdrawn", "主动放弃"),
    UNKNOWN("unknown", "未知");

    private final String code;
    private final String label;

    ExperienceResultEnum(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static ExperienceResultEnum fromCode(String code) {
        for (ExperienceResultEnum item : values()) {
            if (item.code.equals(code)) {
                return item;
            }
        }
        return null;
    }
}
