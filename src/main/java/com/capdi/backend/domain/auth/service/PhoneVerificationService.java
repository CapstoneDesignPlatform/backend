package com.capdi.backend.domain.auth.service;

import com.capdi.backend.domain.auth.dto.PhoneVerificationPurpose;
import com.capdi.backend.domain.auth.dto.PhoneVerifyResponse;
import com.capdi.backend.domain.auth.entity.PhoneVerification;
import com.capdi.backend.domain.auth.repository.PhoneVerificationRepository;
import com.capdi.backend.domain.notification.config.AlimTalkProperties;
import com.capdi.backend.domain.notification.sender.AlimTalkSender;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.global.util.PhoneNumbers;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class PhoneVerificationService {

    private static final int MAX_ATTEMPTS = 5;
    private static final int PER_PHONE_DAILY_LIMIT = 10;
    // 번호를 바꿔가며 전체 한도를 소진하는 것을 막는다. 회사 공용 IP를 고려해 번호 한도보다 넉넉히
    private static final int PER_IP_DAILY_LIMIT = 20;

    private final PhoneVerificationRepository repo;
    private final AlimTalkSender sender;
    private final AlimTalkProperties props;
    private final JwtUtil jwt;
    private final PasswordEncoder encoder;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();
    private final Object[] locks = java.util.stream.Stream.generate(Object::new).limit(64).toArray();

    // created_at은 JPA auditing 컨벤션(JVM 기본 시간대)과 맞춰야 한다.
    private LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneId.systemDefault()));
    }

    // 트랜잭션 없이 실행: 행은 repo.save가 즉시 커밋하고, HTTP 호출 동안 DB 연결을 잡지 않는다.
    public void send(String rawPhone, PhoneVerificationPurpose purpose, String ip) {
        String phone = PhoneNumbers.normalize(rawPhone)
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_PHONE_NUMBER));

        String code = String.format("%06d", secureRandom.nextInt(1_000_000));
        // shortcut: in-process lock, only safe on a single app instance; move to DB/Redis lock if scaled out
        // (per-phone lock, so concurrent sends from one IP to different numbers can overshoot the IP cap by a few)
        synchronized (locks[Math.floorMod(phone.hashCode(), locks.length)]) {
            LocalDateTime now = now();
            repo.findFirstByPhoneOrderByCreatedAtDesc(phone)
                    .filter(v -> v.getCreatedAt().isAfter(now.minusSeconds(60)))
                    .ifPresent(v -> { throw new CustomException(ErrorCode.PHONE_VERIFICATION_TOO_SOON); });

            LocalDateTime todayStart = now.toLocalDate().atStartOfDay();
            if (repo.countByPhoneAndCreatedAtAfter(phone, todayStart) >= PER_PHONE_DAILY_LIMIT) {
                throw new CustomException(ErrorCode.PHONE_VERIFICATION_DAILY_LIMIT);
            }
            if (repo.countByIpAndCreatedAtAfter(ip, todayStart) >= PER_IP_DAILY_LIMIT) {
                throw new CustomException(ErrorCode.PHONE_VERIFICATION_DAILY_LIMIT);
            }
            if (repo.countByCreatedAtAfter(todayStart) >= props.dailyLimit()) {
                throw new CustomException(ErrorCode.PHONE_VERIFICATION_SERVICE_LIMIT);
            }

            repo.saveAndFlush(PhoneVerification.builder()
                    .phone(phone)
                    .ip(ip)
                    .codeHash(encoder.encode(code))
                    .expiresAt(now.plusMinutes(3))
                    .createdAt(now)
                    .build());
        }

        String template = purpose == PhoneVerificationPurpose.CREATE
                ? props.templates().guestCreateAuth() : props.templates().guestLookupAuth();
        try {
            sender.sendAuth(template, phone, Map.of("인증번호", code));
        } catch (RuntimeException e) { // 행은 이미 커밋됨. 발송 실패는 모두 변환
            throw new CustomException(ErrorCode.ALIMTALK_SEND_FAILED);
        }
    }

    @Transactional(noRollbackFor = CustomException.class)
    public PhoneVerifyResponse verify(String rawPhone, String code) {
        String phone = PhoneNumbers.normalize(rawPhone)
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_PHONE_NUMBER));
        LocalDateTime now = now();

        PhoneVerification v = repo.findTopByPhoneOrderByCreatedAtDesc(phone)
                .orElseThrow(() -> new CustomException(ErrorCode.PHONE_VERIFICATION_FAILED));
        if (v.getVerifiedAt() != null || !v.getExpiresAt().isAfter(now) || v.getAttemptCount() >= MAX_ATTEMPTS) {
            throw new CustomException(ErrorCode.PHONE_VERIFICATION_FAILED);
        }
        if (code == null || !encoder.matches(code, v.getCodeHash())) {
            v.increaseAttempt();
            throw new CustomException(ErrorCode.PHONE_VERIFICATION_FAILED);
        }
        v.markVerified(now);
        return new PhoneVerifyResponse(jwt.generatePhoneToken(phone), jwt.phoneTokenExpiresInSeconds());
    }
}
