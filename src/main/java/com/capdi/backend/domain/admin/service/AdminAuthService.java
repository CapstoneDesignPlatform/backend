package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.admin.dto.AdminLoginRequest;
import com.capdi.backend.domain.admin.dto.AdminLoginResponse;
import com.capdi.backend.domain.admin.dto.AdminOtpVerifyRequest;
import com.capdi.backend.domain.admin.entity.AdminMfa;
import com.capdi.backend.domain.admin.entity.AdminMfaChallengeType;
import com.capdi.backend.domain.admin.repository.AdminMfaRepository;
import com.capdi.backend.domain.auth.service.RefreshTokenHasher;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import com.capdi.backend.global.jwt.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminAuthService {

    private static final long CHALLENGE_TTL_SECONDS = 300;
    private static final long ADMIN_ACCESS_TTL_SECONDS = 7_200;

    private final UserRepository userRepository;
    private final AdminMfaRepository adminMfaRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;

    @Transactional
    public AdminLoginResponse login(AdminLoginRequest request) {
        User user = userRepository.findByEmail(request.getEmail().trim())
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        if (user.getUserType() != UserTypeEnum.ADMIN) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }
        if (user.getPassword() == null || !passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new CustomException(ErrorCode.INVALID_PASSWORD);
        }

        AdminMfa mfa = adminMfaRepository.findByUserIdForUpdate(user.getId()).orElse(null);
        boolean setupRequired = mfa == null || !mfa.isEnabled();
        if (mfa == null) {
            mfa = new AdminMfa(user.getId(), AdminTotp.newSecret());
        } else if (setupRequired) {
            mfa.replacePendingSecret(AdminTotp.newSecret());
        }

        String challengeToken = RefreshTokenHasher.newRawToken();
        mfa.startChallenge(RefreshTokenHasher.sha256Hex(challengeToken),
                setupRequired ? AdminMfaChallengeType.ENROLLMENT : AdminMfaChallengeType.LOGIN,
                LocalDateTime.now(ZoneOffset.UTC).plusSeconds(CHALLENGE_TTL_SECONDS));
        adminMfaRepository.save(mfa);

        return AdminLoginResponse.challenge(
                setupRequired ? "SETUP_REQUIRED" : "OTP_REQUIRED",
                user.getName(),
                challengeToken,
                setupRequired ? AdminTotp.provisioningUri(mfa.getTotpSecret(), user.getEmail()) : null,
                CHALLENGE_TTL_SECONDS);
    }

    @Transactional(noRollbackFor = CustomException.class)
    public AdminLoginResponse verifyOtp(AdminOtpVerifyRequest request) {
        String challengeHash = RefreshTokenHasher.sha256Hex(request.getChallengeToken());
        AdminMfa mfa = adminMfaRepository.findByChallengeHashForUpdate(challengeHash)
                .orElseThrow(() -> new CustomException(ErrorCode.ADMIN_MFA_CHALLENGE_INVALID));

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (mfa.isChallengeExpired(now) || mfa.hasExceededChallengeAttempts()) {
            mfa.clearChallenge();
            throw new CustomException(ErrorCode.ADMIN_MFA_CHALLENGE_INVALID);
        }

        Long matchedStep = AdminTotp.matchingTimeStep(
                mfa.getTotpSecret(), request.getCode(), now.toEpochSecond(ZoneOffset.UTC));
        if (matchedStep == null || mfa.hasUsedTimeStep(matchedStep)) {
            mfa.recordFailedAttempt();
            throw new CustomException(ErrorCode.ADMIN_MFA_CHALLENGE_INVALID);
        }

        if (mfa.getChallengeType() == null
                || (mfa.getChallengeType() == AdminMfaChallengeType.LOGIN && !mfa.isEnabled())
                || (mfa.getChallengeType() == AdminMfaChallengeType.ENROLLMENT && mfa.isEnabled())) {
            mfa.clearChallenge();
            throw new CustomException(ErrorCode.ADMIN_MFA_CHALLENGE_INVALID);
        }

        User user = userRepository.findById(mfa.getUserId())
                .filter(candidate -> candidate.getUserType() == UserTypeEnum.ADMIN)
                .orElseThrow(() -> new CustomException(ErrorCode.FORBIDDEN));

        mfa.completeChallenge(matchedStep);
        String accessToken = jwtUtil.generateToken(user.getId(), UserTypeEnum.ADMIN);
        return AdminLoginResponse.authenticated(user.getName(), accessToken, ADMIN_ACCESS_TTL_SECONDS);
    }
}
