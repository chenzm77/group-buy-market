package com.github.chenzm77.goods.types.common;

public class Constants {

    public static class RedisKey {
        public static final String SPU_PREFIX = "goods:spu:";
        public static final String SKU_PREFIX = "goods:sku:";
        public static final String SPU_SALES_PREFIX = "goods:spu:sales:";
    }

    public static class MqTopic {
        public static final String GOODS_EVENT = "goods.event.topic";
    }

    public static class MqTag {
        public static final String PRODUCT_CHANGED = "ProductChanged";
        public static final String PRODUCT_SALES_CHANGED = "ProductSalesChanged";
    }
}
