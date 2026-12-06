package com.example.catalog.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.json.jackson.JacksonJsonpMapper;
import co.elastic.clients.transport.ElasticsearchTransport;
import co.elastic.clients.transport.rest_client.RestClientTransport;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.apache.http.HttpHost;
import org.elasticsearch.client.RestClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ElasticsearchConfig {

    @Bean(destroyMethod = "close")
    RestClient restClient(
            @Value("${spring.elasticsearch.uris:http://localhost:9200}") String uri
    ) {
        return RestClient.builder(HttpHost.create(uri)).build();
    }

    @Bean
    ElasticsearchClient elasticsearchClient(
            RestClient restClient,
            ObjectMapper objectMapper
    ) {
        ObjectMapper elasticsearchMapper = objectMapper.copy()
                .registerModule(new JavaTimeModule());

        ElasticsearchTransport transport = new RestClientTransport(
                restClient,
                new JacksonJsonpMapper(elasticsearchMapper)
        );

        return new ElasticsearchClient(transport);
    }
}