package com.capdi.backend.domain.announcement.repository;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverableRevisionRequest;
import com.capdi.backend.domain.announcement.entity.RevisionRequestStatusEnum;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AnnouncementDeliverableRevisionRequestRepository
        extends JpaRepository<AnnouncementDeliverableRevisionRequest, Long> {

    List<AnnouncementDeliverableRevisionRequest> findAllByDeliverable_IdOrderByIdAsc(Long deliverableId);

    Optional<AnnouncementDeliverableRevisionRequest> findFirstByDeliverable_IdOrderByIdDesc(Long deliverableId);

    Optional<AnnouncementDeliverableRevisionRequest> findFirstByReplacementDeliverable_IdOrderByIdDesc(
            Long replacementDeliverableId);

    List<AnnouncementDeliverableRevisionRequest> findAllByDeliverable_Announcement_IdOrderByIdAsc(
            Long announcementId);

    List<AnnouncementDeliverableRevisionRequest> findAllByDeliverable_Announcement_IdAndStatusIn(
            Long announcementId, Collection<RevisionRequestStatusEnum> statuses);
}
