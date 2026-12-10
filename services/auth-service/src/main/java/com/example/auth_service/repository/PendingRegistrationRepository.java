package com.example.auth_service.repository;

import com.example.auth_service.entity.PendingRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, UUID> {
    Optional<PendingRegistration> findByLogin(String login);

    @Modifying
    @Query("delete from PendingRegistration p where p.expiresAt < :threshold")
    int deleteExpiredBefore(@Param("threshold") Instant threshold);
}
