package com.example.auth_service.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "pending_registrations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PendingRegistration {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    private String login;

    @Setter
    private String passwordHash;

    @Setter
    private String codeHash;

    @Setter
    private Instant expiresAt;

    @Setter
    private Instant lastSentAt;

    private int attempts;

    @Column(insertable = false, updatable = false)
    private Instant createdAt;

    public PendingRegistration(String login, String passwordHash, String codeHash, Instant expiresAt) {
        this.login = login;
        this.passwordHash = passwordHash;
        this.codeHash = codeHash;
        this.expiresAt = expiresAt;
        this.lastSentAt = Instant.now();
        this.attempts = 0;
    }

    public void incrementAttempts(){
        attempts++;
    }
    public void resetAttempts(){
        attempts = 0;
    }
}
