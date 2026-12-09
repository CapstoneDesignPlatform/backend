package com.capdi.backend.domain.payment.service;

import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.payment.dto.GuestPaymentAccessResponse;
import com.capdi.backend.domain.payment.repository.PaymentRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import com.capdi.backend.global.jwt.JwtUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GuestPaymentCapabilityService {
    private final AnnouncementRepository announcements;
    private final PaymentRepository payments;
    private final JwtUtil jwt;

    public GuestPaymentAccessResponse issue(String code, String phoneToken, String scope) {
        String phone = jwt.getVerifiedPhone(phoneToken);
        var announcement = announcements.findByAnnouncementCode(code)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (!announcement.isGuestOwnedBy(phone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        String token = jwt.generateGuestPaymentCapability(code, scope);
        return GuestPaymentAccessResponse.of(token, jwt.guestPaymentCapabilityExpiresInSeconds(), scope);
    }

    public PaymentActor actor(String code, String token, String scope, Long paymentId) {
        String tokenCode = jwt.getGuestPaymentAnnouncementCode(token, scope);
        if (!java.util.Objects.equals(code, tokenCode)) throw new CustomException(ErrorCode.PAYMENT_NOT_FOUND);
        var announcement = announcements.findByAnnouncementCode(code)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (!announcement.isGuest()) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        if (paymentId != null) {
            var payment = payments.findById(paymentId).orElseThrow(() -> new CustomException(ErrorCode.PAYMENT_NOT_FOUND));
            if (!java.util.Objects.equals(payment.getAnnouncementCode(), code)
                    || !java.util.Objects.equals(payment.getGuestClientInfoId(), announcement.getClientInfo().getId()))
                throw new CustomException(ErrorCode.PAYMENT_NOT_FOUND);
        }
        return PaymentActor.guestCapability(announcement.getClientInfo().getId());
    }
}
