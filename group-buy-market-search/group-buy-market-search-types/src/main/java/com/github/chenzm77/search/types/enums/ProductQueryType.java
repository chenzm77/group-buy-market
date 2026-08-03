package com.github.chenzm77.search.types.enums;

public enum ProductQueryType {
    HOME,
    KEYWORD_DEFAULT,
    SALES_DESC,
    PRICE_DESC,
    PRICE_ASC,
    ACTIVITY_ONLY;

    public static ProductQueryType of(String code) {
        if (code == null) {
            return KEYWORD_DEFAULT;
        }
        for (ProductQueryType type : values()) {
            if (type.name().equalsIgnoreCase(code)) {
                return type;
            }
        }
        return KEYWORD_DEFAULT;
    }
}
