package mianjingbay.forum.api.model.enums.experience;

import lombok.Getter;

@Getter
public enum ExperienceSeasonEnum {
    SPRING("spring", "春招"),
    SUMMER("summer", "暑期"),
    FALL("fall", "秋招"),
    OTHER("other", "其他");

    private final String code;
    private final String label;

    ExperienceSeasonEnum(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static ExperienceSeasonEnum fromCode(String code) {
        for (ExperienceSeasonEnum item : values()) {
            if (item.code.equals(code)) {
                return item;
            }
        }
        return null;
    }
}
