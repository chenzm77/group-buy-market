package com.github.chenzm77.goods.app.integration.inbound.event;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ProductChangedEventMessage(long spuId, String changeType) {}
