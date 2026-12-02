package com.example.flightbooking.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "actor_email", nullable = false)
    private String actorEmail;

    @Column(nullable = false, length = 64)
    private String action;

    @Column(name = "target_code", length = 64)
    private String targetCode;

    @Column(columnDefinition = "TEXT")
    private String details;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt = Instant.now();

    public AuditLog() {}

    public AuditLog(String actorEmail, String action, String targetCode, String details) {
        this.actorEmail = actorEmail;
        this.action = action;
        this.targetCode = targetCode;
        this.details = details;
    }

    public UUID getId() { return id; }
    public String getActorEmail() { return actorEmail; }
    public String getAction() { return action; }
    public String getTargetCode() { return targetCode; }
    public String getDetails() { return details; }
    public Instant getCreatedAt() { return createdAt; }
}