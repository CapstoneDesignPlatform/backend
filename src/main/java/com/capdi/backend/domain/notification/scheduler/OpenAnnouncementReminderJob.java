package com.capdi.backend.domain.notification.scheduler;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.notification.config.AlimTalkProperties;
import com.capdi.backend.domain.notification.listener.ProgressNotificationListener;
import com.capdi.backend.domain.notification.sender.AlimTalkSender;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class OpenAnnouncementReminderJob {

	private final AnnouncementRepository announcementRepository;
	private final BidRepository bidRepository;
	private final AlimTalkSender sender;
	private final AlimTalkProperties properties;
	private final Clock clock;

	// shortcut: 대상 전체를 한 번에 조회(user/clientInfo는 fetch-join), 수천 건이 되면 페이지 단위로 나눈다
	// 트랜잭션 없이 건별 조건부 UPDATE만 해서 동시에 마감된 의뢰를 덮어쓰지 않는다
	@Scheduled(cron = "0 0 10 * * *", zone = "Asia/Seoul")
	public void run() {
		// created_at은 JVM 기본 시간대로 기록되므로 같은 시간대로 맞춘다
		LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneId.systemDefault()));
		for (Announcement a : announcementRepository
				.findAllByStatusAndProgressStepAndCreatedAtBeforeAndOpenReminderSentAtIsNull(
						AnnouncementStatusEnum.ACTIVE, AnnouncementProgressStepEnum.STEP_2_BID_CLOSED, now.minusDays(7))) {
			if (bidRepository.countByAnnouncement(a) == 0) {
				continue; // 제안이 없으면 마감할 수 없다. 제안이 오면 다음 실행 때 안내
			}
			// 먼저 기록해 발송 실패 시 재시도하지 않는다. 그 사이 마감/변경됐다면 0건이라 보내지 않는다
			if (announcementRepository.markOpenReminderSent(a.getId(), now, AnnouncementStatusEnum.ACTIVE) != 1) {
				continue;
			}
			String code = a.getAnnouncementCode();
			try {
				ProgressNotificationListener.recipientOf(a).ifPresentOrElse(
						phone -> sender.send(properties.templates().annOpenReminder(), phone,
								Map.of("의뢰명", a.getDisplayTitle())),
						() -> log.info("알림 건너뜀 code={}", code));
			} catch (RuntimeException e) {
				log.warn("의뢰 확인 안내 발송 실패 code={}", code, e);
			}
		}
	}
}
