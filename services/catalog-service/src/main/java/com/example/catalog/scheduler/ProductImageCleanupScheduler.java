package com.example.catalog.scheduler;

import com.example.catalog.adapter.storage.S3ProductImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import software.amazon.awssdk.core.exception.SdkException;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductImageCleanupScheduler {

    private final JdbcTemplate jdbc;
    private final S3ProductImageStorage imageStorage;

    @Scheduled(fixedDelay = 60_000)
    public void deletePendingImages() {
        var keys = jdbc.queryForList("""
                SELECT object_key FROM product_image_deletions
                WHERE next_attempt_at <= now()
                ORDER BY next_attempt_at, object_key LIMIT 100
                """, String.class);

        for (String key : keys) {
            try {
                imageStorage.delete(key);
                jdbc.update("DELETE FROM product_image_deletions WHERE object_key = ?", key);
            } catch (SdkException exception) {
                jdbc.update("""
                        UPDATE product_image_deletions
                        SET next_attempt_at = now() + interval '5 minutes'
                        WHERE object_key = ?
                        """, key);
                log.warn("Could not delete product image {}", key, exception);
            }
        }
    }
}