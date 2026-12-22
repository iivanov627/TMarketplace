package com.example.catalog.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;

@Configuration
public class S3Config {
    @Bean
    S3Client s3Client(
            @Value("${S3_REGION:us-east-1}") String region,
            @Value("${S3_ENDPOINT:}") String endpoint,
            @Value("${S3_PATH_STYLE:false}") boolean pathStyle
    ) {
        var builder = S3Client.builder()
                .region(Region.of(region))
                .forcePathStyle(pathStyle);

        if (!endpoint.isBlank()) {
            builder.endpointOverride(URI.create(endpoint));
        }

        return builder.build();
    }
}