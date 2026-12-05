package com.capdi.backend.domain.announcement.service;

import com.capdi.backend.domain.announcement.dto.ServiceCompletionRequest;
import com.capdi.backend.domain.announcement.dto.ServiceDeliverableResponse;
import com.capdi.backend.domain.announcement.dto.ServiceProgressResponse;
import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.entity.ServiceDeliverableTypeEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementDeliverableRepository;
import com.capdi.backend.domain.announcement.repository.AnnouncementRepository;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.bid.repository.BidRepository;
import com.capdi.backend.domain.expert.dto.ExpertFileUploadResponse;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.domain.expert.service.ExpertFileService;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementServiceProgressService {
    private static final int MAX_FILES_PER_BATCH = 10;
    private static final long MAX_BATCH_SIZE = 50L * 1024 * 1024;

    private final AnnouncementRepository announcements;
    private final AnnouncementDeliverableRepository deliverables;
    private final BidRepository bids;
    private final ExpertFileRepository files;
    private final ExpertFileService fileService;
    private final UserRepository users;

    @Transactional
    public List<ServiceDeliverableResponse> uploadForExpert(
            Long expertUserId, String code, List<MultipartFile> uploadFiles, List<String> requestedTypes) {
        Announcement announcement = lockAnnouncement(code);
        requireServiceStep(announcement, AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED);
        requireSelectedExpert(announcement, expertUserId);
        validateBatch(uploadFiles, requestedTypes);

        var expert = users.findById(expertUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        List<ServiceDeliverableResponse> response = new ArrayList<>(uploadFiles.size());
        for (int i = 0; i < uploadFiles.size(); i++) {
            ExpertFileUploadResponse uploaded = fileService.uploadFile(
                    expertUserId, uploadFiles.get(i), "SERVICE_DELIVERABLE");
            Long fileId = uploaded.getFile().getId();
            ExpertFile file = files.findById(fileId)
                    .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
            ServiceDeliverableTypeEnum type = requestedTypes == null || requestedTypes.isEmpty()
                    ? ServiceDeliverableTypeEnum.OTHER
                    : parseType(requestedTypes.get(i));
            AnnouncementDeliverable saved = deliverables.save(AnnouncementDeliverable.builder()
                    .announcement(announcement)
                    .file(file)
                    .uploadedBy(expert)
                    .documentType(type)
                    .build());
            deliverables.flush();
            response.add(asResponse(saved, expertDownloadPath(code, saved.getId())));
        }
        return response;
    }

    @Transactional
    public ServiceProgressResponse completeService(
            Long expertUserId, String code, ServiceCompletionRequest request) {
        if (request == null || request.completionNote() == null || request.completionNote().isBlank()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        Announcement announcement = lockAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        if (announcement.getProgressStep() != AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED
                || announcement.getStatus() != AnnouncementStatusEnum.CLOSED) {
            if (announcement.getProgressStep().getStepNumber()
                    == AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED.getStepNumber()) {
                return ServiceProgressResponse.from(announcement);
            }
            throw new CustomException(ErrorCode.SERVICE_NOT_IN_PROGRESS);
        }
        if (deliverables.countByAnnouncement_Id(announcement.getId()) < 1) {
            throw new CustomException(ErrorCode.SERVICE_DELIVERABLE_REQUIRED);
        }
        announcement.markServiceCompleted(request.completionNote().trim(), LocalDateTime.now());
        return ServiceProgressResponse.from(announcement);
    }

    @Transactional
    public ServiceProgressResponse receiveAsMember(Long clientUserId, String code) {
        if (clientUserId == null) throw new CustomException(ErrorCode.UNAUTHORIZED);
        Announcement announcement = lockAnnouncement(code);
        if (!announcement.isOwnedBy(clientUserId)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        return receive(announcement);
    }

    @Transactional
    public ServiceProgressResponse receiveAsGuest(String code, String verifiedPhone) {
        Announcement announcement = lockAnnouncement(code);
        if (!announcement.isGuestOwnedBy(verifiedPhone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        return receive(announcement);
    }

    public List<ServiceDeliverableResponse> listForExpert(Long expertUserId, String code) {
        Announcement announcement = findAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        if (announcement.getProgressStep().getStepNumber()
                < AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED.getStepNumber()) {
            throw new CustomException(ErrorCode.SERVICE_NOT_IN_PROGRESS);
        }
        return listDeliverables(announcement, expertDownloadPath(code, null));
    }

    public List<ServiceDeliverableResponse> listForMember(Long clientUserId, String code) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isOwnedBy(clientUserId)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        return listDeliverables(announcement, memberDownloadPath(code, null));
    }

    public List<ServiceDeliverableResponse> listForGuest(String code, String verifiedPhone) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isGuestOwnedBy(verifiedPhone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        return listDeliverables(announcement, guestDownloadPath(code, null));
    }

    public ExpertFileService.DocumentDownload downloadForExpert(Long expertUserId, String code, Long deliverableId) {
        Announcement announcement = findAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    public ExpertFileService.DocumentDownload downloadForMember(Long clientUserId, String code, Long deliverableId) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isOwnedBy(clientUserId)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    public ExpertFileService.DocumentDownload downloadForGuest(String code, Long deliverableId, String verifiedPhone) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isGuestOwnedBy(verifiedPhone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    private ServiceProgressResponse receive(Announcement announcement) {
        if (announcement.getProgressStep().getStepNumber()
                == AnnouncementProgressStepEnum.STEP_6_RECEIVED.getStepNumber()) {
            return ServiceProgressResponse.from(announcement);
        }
        requireServiceStep(announcement, AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED);
        announcement.markServiceReceived(LocalDateTime.now());
        return ServiceProgressResponse.from(announcement);
    }

    private void validateBatch(List<MultipartFile> uploadFiles, List<String> types) {
        if (uploadFiles == null || uploadFiles.isEmpty() || uploadFiles.size() > MAX_FILES_PER_BATCH) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        if (types != null && !types.isEmpty() && types.size() != uploadFiles.size()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        long total = 0;
        for (MultipartFile file : uploadFiles) {
            if (file == null || file.isEmpty()) throw new CustomException(ErrorCode.INVALID_INPUT);
            total += file.getSize();
            if (total > MAX_BATCH_SIZE) throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        if (types != null) types.forEach(this::parseType);
    }

    private ServiceDeliverableTypeEnum parseType(String value) {
        try {
            return value == null || value.isBlank()
                    ? ServiceDeliverableTypeEnum.OTHER
                    : ServiceDeliverableTypeEnum.valueOf(value.trim());
        } catch (IllegalArgumentException invalid) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
    }

    private void requireSelectedExpert(Announcement announcement, Long expertUserId) {
        Bid bid = bids.findByAnnouncementAndExpertUserId(announcement, expertUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN));
        if (bid.getStatus() != BidStatusEnum.SELECTED) {
            throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        }
    }

    private void requireServiceStep(Announcement announcement, AnnouncementProgressStepEnum expected) {
        if (announcement.getProgressStep() != expected
                || announcement.getStatus() != AnnouncementStatusEnum.CLOSED) {
            throw new CustomException(ErrorCode.SERVICE_NOT_IN_PROGRESS);
        }
    }

    private void requireDeliverablesReleased(Announcement announcement) {
        if (announcement.getProgressStep().getStepNumber()
                < AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED.getStepNumber()) {
            throw new CustomException(ErrorCode.SERVICE_NOT_IN_PROGRESS);
        }
    }

    private List<ServiceDeliverableResponse> listDeliverables(Announcement announcement, String downloadPathTemplate) {
        return deliverables.findAllByAnnouncement_IdOrderByIdAsc(announcement.getId()).stream()
                .map(item -> asResponse(item, downloadPathTemplate.replace("{id}", item.getId().toString())))
                .toList();
    }

    private ServiceDeliverableResponse asResponse(AnnouncementDeliverable deliverable, String downloadPath) {
        return ServiceDeliverableResponse.from(deliverable, downloadPath);
    }

    private String expertDownloadPath(String code, Long id) {
        return "/api/expert/job-posts/" + code + "/deliverables/" + (id == null ? "{id}" : id) + "/download";
    }

    private String memberDownloadPath(String code, Long id) {
        return "/api/announcements/" + code + "/deliverables/" + (id == null ? "{id}" : id) + "/download";
    }

    private String guestDownloadPath(String code, Long id) {
        return "/api/announcements/guest/" + code + "/deliverables/" + (id == null ? "{id}" : id) + "/download";
    }

    private AnnouncementDeliverable findDeliverable(Announcement announcement, Long deliverableId) {
        return deliverables.findByIdAndAnnouncement_Id(deliverableId, announcement.getId())
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
    }

    private Announcement lockAnnouncement(String code) {
        return announcements.findByAnnouncementCodeWithLock(code)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
    }

    private Announcement findAnnouncement(String code) {
        return announcements.findByAnnouncementCode(code)
                .orElseThrow(() -> new CustomException(ErrorCode.ANNOUNCEMENT_NOT_FOUND));
    }
}
