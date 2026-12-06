package com.capdi.backend.domain.admin.service;

import com.capdi.backend.domain.admin.dto.*;
import com.capdi.backend.domain.admin.entity.AdminActionTypeEnum;
import com.capdi.backend.domain.admin.entity.AdminLog;
import com.capdi.backend.domain.admin.entity.AdminTargetTypeEnum;
import com.capdi.backend.domain.admin.repository.AdminLogRepository;
import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.announcement.service.AnnouncementService;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.client.repository.ClientRepository;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.domain.user.entity.UserTypeEnum;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class AdminClientService {

    private final UserRepository userRepository;
    private final ClientRepository clientRepository;
    private final AnnouncementRepository announcementRepository;
    private final BidRepository bidRepository;
    private final ExpertProfileRepository expertProfileRepository;
    private final AnnouncementService announcementService;
    private final AdminLogRepository adminLogRepository;

    // 의뢰인 전체 목록 조회 (페이징)
    public Page<AdminClientSummaryResponse> getClientList(String keyword, Pageable pageable) {
        return userRepository.findClientsForAdmin(UserTypeEnum.CLIENT, keyword, pageable)
                .map(user -> {
                    ClientInfo clientInfo = clientRepository.findByUser_Id(user.getId()).orElse(null);
                    return AdminClientSummaryResponse.from(user, clientInfo);
                });
    }

    // 의뢰인 상세 조회
    public AdminClientResponse getClientDetail(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        if (user.getUserType() != UserTypeEnum.CLIENT) {
            throw new CustomException(ErrorCode.USER_NOT_FOUND);
        }

        ClientInfo clientInfo = clientRepository.findByUser_Id(userId).orElse(null);
        return AdminClientResponse.from(user, clientInfo);
    }

    // 특정 의뢰인의 공고 목록 조회
    public List<AdminAnnouncementSummaryResponse> getAnnouncementsByClient(Long userId) {
        userRepository.findById(userId).filter(user -> user.getUserType() == UserTypeEnum.CLIENT)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        ClientInfo clientInfo = clientRepository.findByUser_Id(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.CLIENT_INFO_NOT_FOUND));

        List<Announcement> announcements = announcementRepository.findAllByClientInfo(clientInfo);
        Map<Long, Integer> bidCounts = getBidCounts(announcements);
        return announcements.stream()
                .map(announcement -> AdminAnnouncementSummaryResponse.from(
                        announcement, bidCounts.getOrDefault(announcement.getId(), 0)))
                .toList();
    }

    // 전체 공고 목록 조회 (페이징, 상태 필터)
    public List<AdminAnnouncementSummaryResponse> getAnnouncementList(AnnouncementStatusEnum status,
                                                                        String keyword) {
        List<Announcement> announcements = announcementRepository.findAllForAdmin(status, keyword);
        Map<Long, Integer> bidCounts = getBidCounts(announcements);
        return announcements.stream()
                .map(announcement -> AdminAnnouncementSummaryResponse.from(
                        announcement, bidCounts.getOrDefault(announcement.getId(), 0)))
                .toList();
    }

    // 공고 상세 조회 (입찰 리스트 포함)
    public AdminAnnouncementDetailResponse getAnnouncementDetail(String announcementCode) {
        Announcement announcement = announcementRepository.findByAnnouncementCode(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        List<Bid> bids = bidRepository.findAllByAnnouncement(announcement);
        Map<Long, ExpertProfile> profilesByUserId = bids.isEmpty() ? Map.of()
                : expertProfileRepository.findByUserIdIn(bids.stream().map(bid -> bid.getExpertUser().getId()).distinct().toList())
                        .stream().collect(Collectors.toMap(profile -> profile.getUser().getId(), Function.identity()));
        return AdminAnnouncementDetailResponse.from(announcement, bids, profilesByUserId);
    }

    // 공고 상태 변경
    @Transactional
    public void updateAnnouncementStatus(Long adminId, String announcementCode, AnnouncementStatusEnum newStatus) {
        if (newStatus == AnnouncementStatusEnum.CLOSED) {
            announcementService.closeAnnouncementAsAdmin(announcementCode)
                    .ifPresent(announcement -> logStatusChange(adminId, announcement, AnnouncementStatusEnum.ACTIVE));
            return;
        }

        Announcement announcement = announcementRepository.findByAnnouncementCodeWithLock(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));

        if (announcement.getStatus() == newStatus) {
            return;
        }

        if (newStatus != AnnouncementStatusEnum.CANCELLED
                || announcement.getStatus() == AnnouncementStatusEnum.CANCELLED
                || announcement.getProgressStep().getStepNumber()
                    >= AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED.getStepNumber()
                || bidRepository.existsByAnnouncementAndStatus(announcement, BidStatusEnum.SELECTED)) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_INVALID_STATUS_TRANSITION);
        }

        AnnouncementStatusEnum previousStatus = announcement.getStatus();
        announcement.updateStatus(newStatus);
        logStatusChange(adminId, announcement, previousStatus);
    }

    public Page<AdminLog> getAnnouncementStatusHistory(String announcementCode, Pageable pageable) {
        Announcement announcement = announcementRepository.findByAnnouncementCode(announcementCode)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
        return adminLogRepository.findByTargetTypeAndTargetId(AdminTargetTypeEnum.ANNOUNCEMENT, announcement.getId(), pageable);
    }

    Map<Long, Integer> getBidCounts(List<Announcement> announcements) {
        if (announcements.isEmpty()) {
            return Map.of();
        }
        return bidRepository.countsByAnnouncementIds(announcements.stream().map(Announcement::getId).toList()).stream()
                .collect(Collectors.toMap(row -> (Long) row[0], row -> ((Number) row[1]).intValue()));
    }

    private void logStatusChange(Long adminId, Announcement announcement, AnnouncementStatusEnum previousStatus) {
        adminLogRepository.save(AdminLog.builder()
                .adminId(adminId)
                .actionType(AdminActionTypeEnum.ANNOUNCEMENT_STATUS_UPDATE)
                .targetType(AdminTargetTypeEnum.ANNOUNCEMENT)
                .targetId(announcement.getId())
                .description("status: " + previousStatus + " -> " + announcement.getStatus())
                .build());
    }
}
