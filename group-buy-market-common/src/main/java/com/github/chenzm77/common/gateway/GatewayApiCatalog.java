package com.github.chenzm77.common.gateway;

import java.beans.ConstructorProperties;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** 已发布版本的发现目录；不包含默认版本、灰度规则或实例在线状态。 */
public final class GatewayApiCatalog {
    public static final int SCHEMA_VERSION = 2;
    public static final String DATA_ID = "group-buy-market-gateway-catalog.json";

    private final int schemaVersion;
    private final List<String> dataIds;

    @ConstructorProperties({"schemaVersion", "dataIds"})
    public GatewayApiCatalog(int schemaVersion, List<String> dataIds) {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("不支持的总目录格式版本：" + schemaVersion);
        }
        Objects.requireNonNull(dataIds, "dataIds");
        var seen = new HashSet<String>();
        for (String dataId : dataIds) {
            if (!GatewayApiManifest.isVersionedDataId(dataId) || !seen.add(dataId)) {
                throw new IllegalArgumentException("总目录包含非法或重复的版本 DataId：" + dataId);
            }
        }
        this.schemaVersion = schemaVersion;
        this.dataIds = dataIds.stream().sorted().toList();
    }

    public int getSchemaVersion() { return schemaVersion; }
    public List<String> getDataIds() { return dataIds; }

    public GatewayApiCatalog including(String dataId) {
        if (dataIds.contains(dataId))
            return this;
        var merged = new ArrayList<>(dataIds);
        merged.add(dataId);
        return new GatewayApiCatalog(schemaVersion, merged);
    }
}
