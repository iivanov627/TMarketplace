package com.example.catalog.scheduler;

import com.example.catalog.entity.OutboxEvent;
import com.example.catalog.event.ProductSearchEvent;
import com.example.catalog.port.ProductSearchEventPublisher;
import com.example.catalog.service.OutboxEventService;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Component
@RequiredArgsConstructor
@Slf4j
public class OutboxPublisherScheduler {

    private static final int MAX_ERROR_LENGTH = 4000;

    private final OutboxEventService outboxEventService;
    private final ProductSearchEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    @Scheduled(fixedDelayString = "${catalog.outbox.poll-interval:1000}")
    public void publishPendingEvents() {
        for (OutboxEvent outboxEvent : outboxEventService.findPendingEvents()) {
            publishEvent(outboxEvent);
        }
    }

    private void publishEvent(OutboxEvent outboxEvent) {
        try {
            ProductSearchEvent event = objectMapper.treeToValue(
                    outboxEvent.getPayload(),
                    ProductSearchEvent.class
            );

            eventPublisher.publish(event)
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS);

            outboxEventService.markPublished(outboxEvent.getId());

            log.info(
                    "Outbox event published: type={}, productId={}, eventId={}",
                    event.type(),
                    event.productId(),
                    outboxEvent.getId()
            );

        } catch (Exception exception) {
            handleFailure(outboxEvent, exception);
        }
    }

    private void handleFailure(
            OutboxEvent outboxEvent,
            Exception exception
    ) {
        int attempt = outboxEvent.getAttempts();

        long delaySeconds = Math.min(
                300,
                1L << Math.min(attempt + 1, 8)
        );

        String error = exception.getMessage();

        if (error == null || error.isBlank()) {
            error = exception.getClass().getSimpleName();
        }

        if (error.length() > MAX_ERROR_LENGTH) {
            error = error.substring(0, MAX_ERROR_LENGTH);
        }

        outboxEventService.markFailed(
                outboxEvent.getId(),
                error,
                Instant.now().plusSeconds(delaySeconds)
        );

        log.error(
                "Failed to publish outbox event: eventId={}, attempts={}, nextAttemptIn={}s",
                outboxEvent.getId(),
                attempt + 1,
                delaySeconds,
                exception
        );
    }
}