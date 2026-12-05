package com.capdi.backend.domain.notification.listener;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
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

import java.text.NumberFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

@Slf4j
@Component
@RequiredArgsConstructor
public class ProgressNotificationListener {

	private final AnnouncementRepository announcementRepository;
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
