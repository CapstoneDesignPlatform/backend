package com.capdi.backend.domain.announcement.service;

import com.capdi.backend.domain.announcement.dto.AnnouncementCreateRequest;
import com.capdi.backend.domain.announcement.dto.AnnouncementCreateResponse;
import com.capdi.backend.domain.announcement.dto.AnnouncementDetailResponse;
import com.capdi.backend.domain.announcement.dto.ClientAnnouncementListResponse;
import com.capdi.backend.domain.announcement.dto.GuestAnnouncementCreateRequest;
import com.capdi.backend.domain.announcement.dto.ClientAnnouncementListResponse.CurrentAnnouncementDto;
import com.capdi.backend.domain.announcement.dto.ClientAnnouncementListResponse.PastAnnouncementDto;
import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import com.capdi.backend.global.jwt.JwtUtil;
import com.capdi.backend.global.util.PhoneNumbers;
import com.capdi.backend.domain.announcement.dto.AnnouncementResponse;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementService {

    private final AnnouncementRepository announcementRepository;
    private final ClientRepository clientRepository;
    private final UserRepository userRepository;
    private final BidRepository bidRepository;
    private final ExpertProfileRepository expertProfileRepository;
    private final AnnouncementSaverService announcementSaverService;
    private final JwtUtil jwtUtil;

    private static final int MAX_RETRY_COUNT = 3;

    public AnnouncementCreateResponse createAnnouncement(AnnouncementCreateRequest request, Long userId) {
        ClientInfo clientInfo = clientRepository.findByUser_Id(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.CLIENT_INFO_NOT_FOUND));
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        return saveWithGeneratedCode(
                code -> announcementSaverService.save(request, user, clientInfo, code));
    }

    public AnnouncementCreateResponse createGuestAnnouncement(GuestAnnouncementCreateRequest request, String verifiedPhone) {
        return saveWithGeneratedCode(
                code -> announcementSaverService.saveGuest(request.getAnnouncement(), request.getClientInfo(), code, verifiedPhone));
    }

    private AnnouncementCreateResponse saveWithGeneratedCode(Function<String, AnnouncementCreateResponse> save) {

        for (int attempt = 0; attempt < MAX_RETRY_COUNT; attempt++) {
            try {
                return save.apply(AnnouncementCodeGenerator.next());
            } catch (DataIntegrityViolationException failure) {
                if (!isCodeCollision(failure)) {
                    throw failure;
                }
            }
        }
        throw new CustomException(ErrorCode.CODE_GENERATION_FAILED);
    }

    private boolean isCodeCollision(DataIntegrityViolationException failure) {
        for (Throwable cause = failure.getCause(); cause != null; cause = cause.getCause()) {
            if (cause instanceof ConstraintViolationException violation) {
                String constraint = violation.getConstraintName();
                // MySQL may qualify the unique key with the table name.
                return constraint != null && "uk_announcement_code".equalsIgnoreCase(
                        constraint.substring(constraint.lastIndexOf('.') + 1));
            }
        }
        return false;
    }

    public ClientAnnouncementListResponse getClientAnnouncements(Long userId) {
        ClientInfo clientInfo = clientRepository.findByUser_Id(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.CLIENT_INFO_NOT_FOUND));

        List<Announcement> all = announcementRepository
                .findAllByClientInfoOrderByCreatedAtDesc(clientInfo);

        Announcement current = all.stream()
                .filter(a -> a.getStatus() != AnnouncementStatusEnum.CANCELLED
                        && a.getProgressStep().getStepNumber() != AnnouncementProgressStepEnum.STEP_6_RECEIVED.getStepNumber())
                .findFirst()
                .orElse(null);

        List<Announcement> past = current == null ? all
                : all.stream().filter(a -> !a.getId().equals(current.getId())).toList();

        CurrentAnnouncementDto currentDto = buildCurrentDto(current);
        List<PastAnnouncementDto> pastDtos = buildPastDtos(past);

        return ClientAnnouncementListResponse.builder()
                .currentAnnouncement(currentDto)
                .pastAnnouncements(pastDtos)
                .build();
    }

    private CurrentAnnouncementDto buildCurrentDto(Announcement announcement) {
        if (announcement == null) return null;

        List<Bid> bids = bidRepository.findAllByAnnouncement(announcement);
        return CurrentAnnouncementDto.from(announcement, bids, buildProfileMap(bids));
    }

    private Map<Long, ExpertProfile> buildProfileMap(List<Bid> bids) {
        List<Long> expertUserIds = bids.stream()
                .map(b -> b.getExpertUser().getId())
                .toList();
        return expertProfileRepository.findByUserIdIn(expertUserIds)
                .stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p));
    }

    private List<PastAnnouncementDto> buildPastDtos(List<Announcement> past) {
        if (past.isEmpty()) return List.of();

        List<Bid> selectedBids = bidRepository.findAllByAnnouncementInAndStatus(past, BidStatusEnum.SELECTED);

        Map<Long, Bid> selectedBidMap = selectedBids.stream()
                .collect(Collectors.toMap(
                        b -> b.getAnnouncement().getId(),
                        b -> b,
                        (a, b) -> a
                ));

        // 선정된 bid의 전문가 프로필 한 번에 조회
        List<Long> selectedExpertIds = selectedBidMap.values().stream()
                .map(b -> b.getExpertUser().getId())
                .toList();

        Map<Long, ExpertProfile> profileMap = expertProfileRepository
                .findByUserIdIn(selectedExpertIds)
                .stream()
                .collect(Collectors.toMap(p -> p.getUser().getId(), p -> p));

        return past.stream()
                .map(announcement -> {
                    Bid selectedBid = selectedBidMap.get(announcement.getId());
                    ExpertProfile profile = selectedBid != null
                            ? profileMap.get(selectedBid.getExpertUser().getId())
                            : null;
                    return PastAnnouncementDto.from(announcement, selectedBid, profile);
                })
                .toList();
    }

    @Transactional
    public void closeAnnouncement(Long userId, String announcementCode) {
        Announcement announcement = announcementRepository
                .findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        if (!announcement.isOwnedBy(userId)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }

        closeLockedAnnouncement(announcement);
    }

    @Transactional
    public void closeGuestAnnouncement(String announcementCode, String verifiedPhone) {
        Announcement announcement = announcementRepository.findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        if (!announcement.isGuestOwnedBy(verifiedPhone)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }

        closeLockedAnnouncement(announcement);
    }

    @Transactional
    public void startDiagnosisForTest(Long userId, String announcementCode) {
        Announcement announcement = announcementRepository.findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (!announcement.isOwnedBy(userId)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }
        advanceToDiagnosisForTest(announcement);
    }

    @Transactional
    public void startGuestDiagnosisForTest(String announcementCode, String verifiedPhone) {
        Announcement announcement = announcementRepository.findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (!announcement.isGuestOwnedBy(verifiedPhone)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }
        advanceToDiagnosisForTest(announcement);
    }

    private void advanceToDiagnosisForTest(Announcement announcement) {
        if (announcement.getStatus() != AnnouncementStatusEnum.CLOSED
                || announcement.getProgressStep() != AnnouncementProgressStepEnum.STEP_3_EXPERT_SELECTION) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_NOT_IN_SELECTION_STEP);
        }

        long selectedBidCount = bidRepository.findAllByAnnouncementWithLock(announcement).stream()
                .filter(bid -> bid.getStatus() == BidStatusEnum.SELECTED)
                .count();
        if (selectedBidCount != 1) {
            throw new CustomException(ErrorCode.PAYMENT_NOT_ELIGIBLE);
        }

        announcement.updateProgressStep(AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED);
    }

    @Transactional
    public Optional<Announcement> closeAnnouncementAsAdmin(String announcementCode) {
        Announcement announcement = announcementRepository
                .findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        if (announcement.getStatus() == AnnouncementStatusEnum.CLOSED) {
            return Optional.empty();
        }

        closeLockedAnnouncement(announcement);
        return Optional.of(announcement);
    }

    private void closeLockedAnnouncement(Announcement announcement) {
        if (announcement.getStatus() != AnnouncementStatusEnum.ACTIVE) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_NOT_CLOSEABLE);
        }

        if (announcement.getProgressStep() != AnnouncementProgressStepEnum.STEP_2_BID_CLOSED) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_NOT_CLOSEABLE);
        }

        if (!announcement.getClientInfo().isComplete()) {
            throw new CustomException(ErrorCode.CLIENT_INFO_INCOMPLETE);
        }

        if (bidRepository.countByAnnouncement(announcement) == 0) {
            throw new CustomException(ErrorCode.NO_BIDS_TO_CLOSE);
        }

        announcement.updateStatus(AnnouncementStatusEnum.CLOSED);
        announcement.updateProgressStep(AnnouncementProgressStepEnum.STEP_3_EXPERT_SELECTION);
    }

    public AnnouncementDetailResponse getAnnouncementByCode(String announcementCode, String phoneTokenOrNull) {
        Announcement announcement = announcementRepository.findByAnnouncementCode(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        if (announcement.isGuest() && !announcement.isGuestOwnedBy(jwtUtil.getVerifiedPhone(phoneTokenOrNull))) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }

        List<Bid> bids = bidRepository.findAllByAnnouncement(announcement);
        // Guest ownership was verified above; public member lookups keep the existing bid visibility.
        return AnnouncementDetailResponse.from(announcement, bids, buildProfileMap(bids), announcement.isGuest());
    }

    public List<AnnouncementResponse> getGuestAnnouncements(String verifiedPhone) {
        String digits = PhoneNumbers.normalize(verifiedPhone).orElseThrow();
        return announcementRepository.findAllGuestByContactDigits(digits).stream()
                .map(AnnouncementResponse::from).toList();
    }
}
