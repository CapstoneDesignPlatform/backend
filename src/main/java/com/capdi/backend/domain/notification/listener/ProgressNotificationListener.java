package com.capdi.backend.domain.notification.listener;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.MembershipGradeEnum;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.notification.config.AlimTalkProperties;
import com.capdi.backend.domain.notification.event.AnnouncementCreatedEvent;
import com.capdi.backend.domain.notification.event.BidArrivedEvent;
import com.capdi.backend.domain.notification.event.PaymentCompletedEvent;
import com.capdi.backend.domain.notification.sender.AlimTalkSender;
import com.capdi.backend.global.util.PhoneNumbers;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.util.StringUtils;

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProgressNotificationListener {

	private final AnnouncementRepository announcementRepository;
	private final ExpertProfileRepository expertProfileRepository;
	private final AlimTalkSender sender;
	private final AlimTalkProperties properties;

	/** Member: account phone. Guest: client contact. Empty when it is not a mobile number. */
	public static Optional<String> recipientOf(Announcement a) {
		String raw = a.getUser() != null ? a.getUser().getPhone() : a.getClientInfo().getContact();
		return PhoneNumbers.normalize(raw);
	}

	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public void onCreated(AnnouncementCreatedEvent event) {
		notify(event.announcementCode(), properties.templates().annCreated(), null);
		notifyEligibleExperts(event.announcementCode());
	}

	private void notifyEligibleExperts(String announcementCode) {
		if (!properties.expertNewRequestEnabled()) {
			log.info("전문가 신규 의뢰 알림 생략: 발송 비활성화 code={}", announcementCode);
			return;
		}

		String templateCode = properties.templates().expertNewRequest();
		if (!StringUtils.hasText(templateCode)) {
			log.info("전문가 신규 의뢰 알림 생략: 템플릿 코드 미설정 code={}", announcementCode);
			return;
		}

		Optional<Announcement> found = announcementRepository.findByAnnouncementCode(announcementCode);
		if (found.isEmpty()) {
			log.info("전문가 신규 의뢰 알림 생략: 공고 없음 code={}", announcementCode);
			return;
		}

		Announcement announcement = found.get();
		if (announcement.getStatus() != AnnouncementStatusEnum.ACTIVE) {
			return;
		}

		Optional<String> requesterPhone = recipientOf(announcement);
		Set<String> sentPhones = new HashSet<>();
		List<ExpertProfile> profiles = expertProfileRepository
				.findAllByMembershipGradeInAndVerificationStatusAndIsVerifiedTrue(
						List.of(MembershipGradeEnum.SPECIAL, MembershipGradeEnum.PREMIUM),
						VerificationStatusEnum.APPROVED);

		for (ExpertProfile profile : profiles) {
			Optional<String> expertPhone = PhoneNumbers.normalize(profile.getUser().getPhone());
			if (expertPhone.isEmpty()
					|| requesterPhone.filter(expertPhone.get()::equals).isPresent()
					|| !sentPhones.add(expertPhone.get())) {
				continue;
			}

			try {
				sender.send(templateCode, expertPhone.get(),
						Map.of("의뢰항목", announcement.getDisplayTitle()));
			} catch (RuntimeException e) {
				log.warn("전문가 신규 의뢰 알림 발송 실패 code={} expertProfileId={}",
						announcementCode, profile.getId(), e);
			}
		}
	}

	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public void onBidArrived(BidArrivedEvent event) {
		notify(event.announcementCode(), properties.templates().bidReceived(), null);
	}

	@Async
	@TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
	@Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW)
	public void onPaymentCompleted(PaymentCompletedEvent event) {
		String amount = NumberFormat.getIntegerInstance(Locale.KOREA).format(event.amount());
		notify(event.announcementCode(), properties.templates().paymentCompleted(), amount);
	}

	private void notify(String code, String template, String amount) {
		try {
			Optional<Announcement> found = announcementRepository.findByAnnouncementCode(code);
			Optional<String> phone = found.flatMap(ProgressNotificationListener::recipientOf);
			if (phone.isEmpty()) {
				log.info("알림 건너뜀 code={}", code);
				return;
			}
			String title = found.get().getDisplayTitle();
			Map<String, String> params = amount == null
					? Map.of("의뢰명", title)
					: Map.of("의뢰명", title, "결제금액", amount);
			sender.send(template, phone.get(), params);
		} catch (RuntimeException e) {
			log.warn("알림 발송 실패 code={}", code, e);
		}
	}
}
