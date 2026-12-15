package mianjingbay.forum.api.model.enums.experience;

import lombok.Getter;

/** 招聘类型；年份和春秋批次使用独立字段。 */
@Getter
public enum ExperienceRecruitTypeEnum {
    INTERNSHIP("internship", "实习"),
    CAMPUS("campus", "校招"),
    SOCIAL("social", "社招");

    private final String code;
    private final String label;

    ExperienceRecruitTypeEnum(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static ExperienceRecruitTypeEnum fromCode(String code) {
        for (ExperienceRecruitTypeEnum item : values()) {
            if (item.code.equals(code)) {
                return item;
            }
        }
        return null;
    }
}
