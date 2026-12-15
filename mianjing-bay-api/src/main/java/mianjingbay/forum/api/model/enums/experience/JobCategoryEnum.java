package mianjingbay.forum.api.model.enums.experience;

import lombok.Getter;

@Getter
public enum JobCategoryEnum {
    BACKEND("backend", "后端开发"),
    FRONTEND("frontend", "前端开发"),
    ALGORITHM("algorithm", "算法"),
    DATA("data", "数据"),
    QA("qa", "测试"),
    OPS("ops", "运维"),
    SECURITY("security", "安全"),
    PRODUCT("product", "产品"),
    DESIGN("design", "设计"),
    OTHER("other", "其他");

    private final String code;
    private final String label;

    JobCategoryEnum(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public static JobCategoryEnum fromCode(String code) {
        for (JobCategoryEnum item : values()) {
            if (item.code.equals(code)) {
                return item;
            }
        }
        return null;
    }
}
