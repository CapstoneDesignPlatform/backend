package com.capdi.backend.domain.auth.repository;

import com.capdi.backend.domain.auth.entity.PhoneVerification;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.time.LocalDateTime;
import java.util.Optional;

public interface PhoneVerificationRepository extends JpaRepository<PhoneVerification, Long> {
    Optional<PhoneVerification> findFirstByPhoneOrderByCreatedAtDesc(String phone);

    /** verify 전용: 시도 횟수 갱신 경합을 막기 위해 행을 잠그고 읽는다. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PhoneVerification> findTopByPhoneOrderByCreatedAtDesc(String phone);

    long countByPhoneAndCreatedAtAfter(String phone, LocalDateTime t);

    long countByIpAndCreatedAtAfter(String ip, LocalDateTime t);

    long countByCreatedAtAfter(LocalDateTime t);
}
