package com.capdi.backend.domain.admin.entity;

import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "admin_mfa", uniqueConstraints = {
        @UniqueConstraint(name = "uk_admin_mfa_challenge_hash", columnNames = "challenge_hash")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminMfa extends BaseTimeEntity {

    private static final int MAX_CHALLENGE_ATTEMPTS = 5;

    @Id
    @Column(name = "user_id")
    private Long userId;

    @Column(name = "totp_secret", nullable = false, length = 64)
    private String totpSecret;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Column(name = "challenge_hash", length = 64)
    private String challengeHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "challenge_type", length = 20)
    private AdminMfaChallengeType challengeType;

    @Column(name = "challenge_expires_at")
    private LocalDateTime challengeExpiresAt;

    @Column(name = "challenge_attempt_count", nullable = false)
    private int challengeAttemptCount;

    @Column(name = "last_used_time_step")
    private Long lastUsedTimeStep;

    public AdminMfa(Long userId, String totpSecret) {
        this.userId = userId;
        this.totpSecret = totpSecret;
        this.enabled = false;
        this.challengeAttemptCount = 0;
    }

    public void startChallenge(String challengeHash, AdminMfaChallengeType type, LocalDateTime expiresAt) {
        this.challengeHash = challengeHash;
        this.challengeType = type;
        this.challengeExpiresAt = expiresAt;
        this.challengeAttemptCount = 0;
    }

    public void replacePendingSecret(String secret) {
        if (enabled) {
            throw new IllegalStateException("An enabled TOTP secret cannot be replaced during login.");
        }
        this.totpSecret = secret;
    }

    public void recordFailedAttempt() {
        challengeAttemptCount++;
        if (challengeAttemptCount >= MAX_CHALLENGE_ATTEMPTS) {
            clearChallenge();
        }
    }

    public boolean hasExceededChallengeAttempts() {
        return challengeAttemptCount >= MAX_CHALLENGE_ATTEMPTS;
    }

    public boolean isChallengeExpired(LocalDateTime now) {
        return challengeExpiresAt == null || !challengeExpiresAt.isAfter(now);
    }

    public boolean hasUsedTimeStep(long timeStep) {
        return lastUsedTimeStep != null && timeStep <= lastUsedTimeStep;
    }

    public void completeChallenge(long timeStep) {
        if (challengeType == AdminMfaChallengeType.ENROLLMENT) {
            enabled = true;
        }
        lastUsedTimeStep = timeStep;
        clearChallenge();
    }

    public void clearChallenge() {
        challengeHash = null;
        challengeType = null;
        challengeExpiresAt = null;
        challengeAttemptCount = 0;
    }
}
