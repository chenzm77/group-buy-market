package com.github.chenzm77.search.infrastructure.adapter.index;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.ElasticsearchAsyncClient;
import org.elasticsearch.client.RestClientBuilder;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.github.chenzm77.search.domain.index.model.aggregate.SpuIndexDoc;
import lombok.Data;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "search.elasticsearch")
public class ElasticsearchClientConfig {

    private String host = "localhost";
    private int port = 9200;
    private String scheme = "http";
    private int maxConnPerRoute = RestClientBuilder.DEFAULT_MAX_CONN_PER_ROUTE;
    private int maxConnTotal = RestClientBuilder.DEFAULT_MAX_CONN_TOTAL;

    @Bean
    public RestClient elasticsearchRestClient() {
        return RestClient.builder(new HttpHost(host, port, scheme))
                .setHttpClientConfigCallback(http -> http.setMaxConnPerRoute(maxConnPerRoute)
                        .setMaxConnTotal(maxConnTotal))
                .build();
    }

    @Bean
    public ElasticsearchTransport elasticsearchTransport(RestClient elasticsearchRestClient) {
        JacksonJsonpMapper mapper = new JacksonJsonpMapper();
        // 旧商品文档已包含累计销量 sales，可以忽略旧统计字段。
        mapper.objectMapper().configOverride(SpuIndexDoc.class)
                .setIgnorals(JsonIgnoreProperties.Value.forIgnoredProperties("effective", "refunded", "net"));
        return new RestClientTransport(elasticsearchRestClient, mapper);
    }

    @Bean
    public ElasticsearchAsyncClient elasticsearchAsyncClient(ElasticsearchTransport elasticsearchTransport) {
        return new ElasticsearchAsyncClient(elasticsearchTransport);
    }

    @Bean
    public ElasticsearchClient elasticsearchClient(ElasticsearchTransport elasticsearchTransport) {
        return new ElasticsearchClient(elasticsearchTransport);
    }
}
