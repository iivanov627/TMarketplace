package com.example.catalog.service;

import com.example.catalog.entity.OutboxEvent;
import com.example.catalog.event.ProductSearchEvent;
import com.example.catalog.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OutboxEventService {

    private final OutboxEventRepository outboxRepository;
    private final ObjectMapper objectMapper;

    @Transactional(propagation = Propagation.MANDATORY)
    public void save(ProductSearchEvent event) {
        OutboxEvent outboxEvent = OutboxEvent.create(
                event.productId(),
                event.type().name(),
                objectMapper.valueToTree(event)
        );

        outboxRepository.save(outboxEvent);
    }

    @Transactional(readOnly = true)
    public List<OutboxEvent> findPendingEvents() {
        return outboxRepository
                .findTop100ByPublishedAtIsNullAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                        Instant.now()
                );
    }

    @Transactional
    public void markPublished(UUID eventId) {
        OutboxEvent event = outboxRepository.findById(eventId)
                .orElseThrow();

        event.markPublished();
    }

    @Transactional
    public void markFailed(
            UUID eventId,
            String error,
            Instant nextAttemptAt
    ) {
        OutboxEvent event = outboxRepository.findById(eventId)
                .orElseThrow();

        event.markFailed(error, nextAttemptAt);
    }
}