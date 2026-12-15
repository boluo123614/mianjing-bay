package mianjingbay.forum.api.model.enums.experience;

import lombok.Getter;

@Getter
public enum ExperienceRoundStageEnum {
    WRITTEN("written", "笔试"),
    TECHNICAL("technical", "技术面"),
    HR("hr", "HR 面"),
    MANAGER("manager", "主管面"),
    OTHER("other", "其他面");

    private final String code;
    private final String label;

    ExperienceRoundStageEnum(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static ExperienceRoundStageEnum fromCode(String code) {
        for (ExperienceRoundStageEnum item : values()) {
            if (item.code.equals(code)) {
                return item;
            }
        }
        return null;
    }

    public String roundLabel(int order) {
        if (this == WRITTEN && order == 1) {
            return label;
        }
        if (this == WRITTEN) {
            return "笔试" + chineseNumber(order);
        }
        if (this == HR) {
            return "HR " + chineseNumber(order) + "面";
        }
        return label.substring(0, label.length() - 1) + chineseNumber(order) + "面";
    }

    private static String chineseNumber(int value) {
        String[] digits = {"", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十"};
        if (value > 0 && value <= 10) {
            return digits[value];
        }
        return String.valueOf(value);
    }
}
