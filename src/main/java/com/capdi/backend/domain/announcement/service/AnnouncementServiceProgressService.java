package com.capdi.backend.domain.announcement.service;

import com.capdi.backend.domain.announcement.dto.ServiceCompletionRequest;
import com.capdi.backend.domain.announcement.dto.ServiceDeliverableResponse;
import com.capdi.backend.domain.announcement.dto.ServiceProgressResponse;
import com.capdi.backend.domain.announcement.dto.ServiceRevisionRequestInput;
import com.capdi.backend.domain.announcement.dto.ServiceRevisionRequestResponse;
import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverableRevisionRequest;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.entity.DeliverableReviewStatusEnum;
import com.capdi.backend.domain.announcement.entity.RevisionRequestStatusEnum;
import com.capdi.backend.domain.announcement.entity.RevisionRequesterTypeEnum;
import com.capdi.backend.domain.announcement.entity.ServiceDeliverableTypeEnum;
import com.capdi.backend.domain.announcement.repository.AnnouncementDeliverableRepository;
import com.capdi.backend.domain.announcement.repository.AnnouncementDeliverableRevisionRequestRepository;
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
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementServiceProgressService {
    private static final int MAX_FILES_PER_BATCH = 10;
    private static final long MAX_BATCH_SIZE = 50L * 1024 * 1024;

    private final AnnouncementRepository announcements;
    private final AnnouncementDeliverableRepository deliverables;
    private final AnnouncementDeliverableRevisionRequestRepository revisionRequests;
    private final BidRepository bids;
    private final ExpertFileRepository files;
    private final ExpertFileService fileService;
    private final UserRepository users;
    private final com.capdi.backend.domain.payment.service.FinancialWorkflowPersistenceService settlement;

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
        List<AnnouncementDeliverable> current = currentDeliverables(announcement);
        if (current.isEmpty()) {
            throw new CustomException(ErrorCode.SERVICE_DELIVERABLE_REQUIRED);
        }
        current.forEach(AnnouncementDeliverable::submitForReview);
        announcement.markServiceCompleted(request.completionNote().trim(), LocalDateTime.now());
        return ServiceProgressResponse.from(announcement);
    }

    @Transactional
    public ServiceDeliverableResponse replaceForExpert(
            Long expertUserId, String code, Long deliverableId, MultipartFile replacementFile, String requestedType) {
        Announcement announcement = lockAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        AnnouncementDeliverable previous = findDeliverable(announcement, deliverableId);
        boolean isDraft = announcement.getProgressStep() == AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED
                && previous.getReviewStatus() == DeliverableReviewStatusEnum.DRAFT;
        boolean isRequested = announcement.getProgressStep() == AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED
                && previous.getReviewStatus() == DeliverableReviewStatusEnum.REVISION_REQUESTED;
        if ((!isDraft && !isRequested) || announcement.getStatus() != AnnouncementStatusEnum.CLOSED) {
            throw new CustomException(ErrorCode.DELIVERABLE_NOT_EDITABLE);
        }
        if (replacementFile == null || replacementFile.isEmpty()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }

        ServiceDeliverableTypeEnum type = requestedType == null || requestedType.isBlank()
                ? previous.getDocumentType() : parseType(requestedType);
        ExpertFileUploadResponse uploaded = fileService.uploadFile(expertUserId, replacementFile, "SERVICE_DELIVERABLE");
        ExpertFile file = files.findById(uploaded.getFile().getId())
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        var expert = users.findById(expertUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));

        AnnouncementDeliverable replacement = deliverables.saveAndFlush(AnnouncementDeliverable.builder()
                .announcement(announcement)
                .file(file)
                .uploadedBy(expert)
                .documentType(type)
                .reviewStatus(isRequested
                        ? DeliverableReviewStatusEnum.PENDING_REVIEW : DeliverableReviewStatusEnum.DRAFT)
                .revisionNo(previous.getRevisionNo() + 1)
                .replaces(previous)
                .build());
        previous.supersede();
        if (isRequested) {
            LocalDateTime now = LocalDateTime.now();
            revisionRequests.findAllByDeliverable_IdOrderByIdAsc(previous.getId()).stream()
                    .filter(request -> request.getStatus() == RevisionRequestStatusEnum.OPEN)
                    .forEach(request -> request.markResubmitted(replacement, now));
        }
        return asResponse(replacement, expertDownloadPath(code, replacement.getId()));
    }

    @Transactional
    public ServiceDeliverableResponse deleteDraftForExpert(Long expertUserId, String code, Long deliverableId) {
        Announcement announcement = lockAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        if (announcement.getProgressStep() != AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED
                || deliverable.getReviewStatus() != DeliverableReviewStatusEnum.DRAFT) {
            throw new CustomException(ErrorCode.DELIVERABLE_NOT_EDITABLE);
        }
        deliverable.withdraw(LocalDateTime.now());
        return asResponse(deliverable, null);
    }

    @Transactional
    public ServiceRevisionRequestResponse rejectAsMember(
            Long clientUserId, String code, Long deliverableId, ServiceRevisionRequestInput request) {
        if (clientUserId == null) throw new CustomException(ErrorCode.UNAUTHORIZED);
        Announcement announcement = lockAnnouncement(code);
        if (!announcement.isOwnedBy(clientUserId)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        var requester = users.findById(clientUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        return reject(announcement, deliverableId, request, requester, RevisionRequesterTypeEnum.MEMBER);
    }

    @Transactional
    public ServiceRevisionRequestResponse rejectAsGuest(
            String code, Long deliverableId, ServiceRevisionRequestInput request, String verifiedPhone) {
        Announcement announcement = lockAnnouncement(code);
        if (!announcement.isGuestOwnedBy(verifiedPhone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        return reject(announcement, deliverableId, request, null, RevisionRequesterTypeEnum.GUEST);
    }

    public List<ServiceRevisionRequestResponse> revisionHistoryForExpert(
            Long expertUserId, String code, Long deliverableId) {
        Announcement announcement = findAnnouncement(code);
        requireSelectedExpert(announcement, expertUserId);
        AnnouncementDeliverable requested = findDeliverable(announcement, deliverableId);
        List<AnnouncementDeliverable> allDeliverables = deliverables
                .findAllByAnnouncement_IdOrderByIdAsc(announcement.getId());
        Set<Long> chain = revisionChain(requested, allDeliverables);
        return revisionRequests.findAllByDeliverable_Announcement_IdOrderByIdAsc(announcement.getId()).stream()
                .filter(item -> chain.contains(item.getDeliverable().getId())
                        || item.getReplacementDeliverable() != null
                        && chain.contains(item.getReplacementDeliverable().getId()))
                .map(ServiceRevisionRequestResponse::from)
                .toList();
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
        requireDownloadable(deliverable);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    public ExpertFileService.DocumentDownload downloadForMember(Long clientUserId, String code, Long deliverableId) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isOwnedBy(clientUserId)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        requireDownloadable(deliverable);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    public ExpertFileService.DocumentDownload downloadForGuest(String code, Long deliverableId, String verifiedPhone) {
        Announcement announcement = findAnnouncement(code);
        if (!announcement.isGuestOwnedBy(verifiedPhone)) throw new CustomException(ErrorCode.ANNOUNCEMENT_FORBIDDEN);
        requireDeliverablesReleased(announcement);
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        requireDownloadable(deliverable);
        return fileService.downloadServiceDeliverableFile(deliverable.getFile().getId());
    }

    private ServiceProgressResponse receive(Announcement announcement) {
        if (announcement.getProgressStep().getStepNumber()
                == AnnouncementProgressStepEnum.STEP_6_RECEIVED.getStepNumber()) {
            settlement.initializeAfterReceipt(announcement.getId(), announcement.getSelectionRound());
            return ServiceProgressResponse.from(announcement);
        }
        requireServiceStep(announcement, AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED);
        List<AnnouncementDeliverable> current = currentDeliverables(announcement);
        if (current.isEmpty()) throw new CustomException(ErrorCode.SERVICE_DELIVERABLE_REQUIRED);
        if (current.stream().anyMatch(item -> item.getReviewStatus() == DeliverableReviewStatusEnum.REVISION_REQUESTED
                || item.getReviewStatus() == DeliverableReviewStatusEnum.DRAFT)) {
            throw new CustomException(ErrorCode.SERVICE_REVISION_REQUIRED);
        }
        current.stream().filter(item -> item.getReviewStatus() == DeliverableReviewStatusEnum.PENDING_REVIEW)
                .forEach(AnnouncementDeliverable::accept);
        LocalDateTime now = LocalDateTime.now();
        revisionRequests.findAllByDeliverable_Announcement_IdAndStatusIn(announcement.getId(),
                        List.of(RevisionRequestStatusEnum.OPEN, RevisionRequestStatusEnum.RESUBMITTED))
                .forEach(request -> request.resolve(now));
        announcement.markServiceReceived(LocalDateTime.now());
        settlement.initializeAfterReceipt(announcement.getId(), announcement.getSelectionRound());
        return ServiceProgressResponse.from(announcement);
    }

    private ServiceRevisionRequestResponse reject(
            Announcement announcement,
            Long deliverableId,
            ServiceRevisionRequestInput request,
            com.capdi.backend.domain.user.entity.User requester,
            RevisionRequesterTypeEnum requesterType) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        if (announcement.getStatus() != AnnouncementStatusEnum.CLOSED
                || announcement.getProgressStep() != AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED) {
            throw new CustomException(ErrorCode.SERVICE_NOT_IN_PROGRESS);
        }
        AnnouncementDeliverable deliverable = findDeliverable(announcement, deliverableId);
        if (deliverable.getReviewStatus() != DeliverableReviewStatusEnum.PENDING_REVIEW) {
            throw new CustomException(ErrorCode.DELIVERABLE_NOT_EDITABLE);
        }
        deliverable.requestRevision();
        AnnouncementDeliverableRevisionRequest revisionRequest = revisionRequests.save(
                AnnouncementDeliverableRevisionRequest.builder()
                        .deliverable(deliverable)
                        .requestedBy(requester)
                        .requesterType(requesterType)
                        .message(request.message().trim())
                        .build());
        revisionRequests.flush();
        return ServiceRevisionRequestResponse.from(revisionRequest);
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
        return currentDeliverables(announcement).stream()
                .map(item -> asResponse(item, downloadPathTemplate.replace("{id}", item.getId().toString())))
                .toList();
    }

    private ServiceDeliverableResponse asResponse(AnnouncementDeliverable deliverable, String downloadPath) {
        var latestRequest = revisionRequests.findFirstByDeliverable_IdOrderByIdDesc(deliverable.getId())
                .or(() -> revisionRequests.findFirstByReplacementDeliverable_IdOrderByIdDesc(deliverable.getId()))
                .orElse(null);
        return ServiceDeliverableResponse.from(deliverable, downloadPath, latestRequest);
    }

    private List<AnnouncementDeliverable> currentDeliverables(Announcement announcement) {
        return deliverables.findCurrentByAnnouncementId(announcement.getId(),
                List.of(DeliverableReviewStatusEnum.SUPERSEDED, DeliverableReviewStatusEnum.WITHDRAWN));
    }

    private void requireDownloadable(AnnouncementDeliverable deliverable) {
        if (deliverable.getReviewStatus() == DeliverableReviewStatusEnum.SUPERSEDED
                || deliverable.getReviewStatus() == DeliverableReviewStatusEnum.WITHDRAWN) {
            throw new CustomException(ErrorCode.NOT_FOUND);
        }
    }

    private Set<Long> revisionChain(AnnouncementDeliverable requested, List<AnnouncementDeliverable> all) {
        Set<Long> ids = new HashSet<>();
        AnnouncementDeliverable root = requested;
        while (root.getReplaces() != null) root = root.getReplaces();
        ids.add(root.getId());
        boolean changed;
        do {
            changed = false;
            for (AnnouncementDeliverable item : all) {
                if (item.getReplaces() != null && ids.contains(item.getReplaces().getId()) && ids.add(item.getId())) {
                    changed = true;
                }
            }
        } while (changed);
        return ids;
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
