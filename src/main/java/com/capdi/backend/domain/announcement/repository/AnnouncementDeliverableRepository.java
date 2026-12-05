package com.capdi.backend.domain.announcement.repository;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import com.capdi.backend.domain.announcement.entity.DeliverableReviewStatusEnum;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.Collection;

public interface AnnouncementDeliverableRepository extends JpaRepository<AnnouncementDeliverable, Long> {
    List<AnnouncementDeliverable> findAllByAnnouncement_IdOrderByIdAsc(Long announcementId);
    Optional<AnnouncementDeliverable> findByIdAndAnnouncement_Id(Long id, Long announcementId);
    boolean existsByFile_Id(Long fileId);
    long countByAnnouncement_Id(Long announcementId);

    @Query("select d from AnnouncementDeliverable d where d.announcement.id = :announcementId "
            + "and d.reviewStatus not in :excluded order by d.id asc")
    List<AnnouncementDeliverable> findCurrentByAnnouncementId(
            @Param("announcementId") Long announcementId,
            @Param("excluded") Collection<DeliverableReviewStatusEnum> excluded);

    long countByAnnouncement_IdAndReviewStatusIn(
            Long announcementId, Collection<DeliverableReviewStatusEnum> statuses);

    long countByAnnouncement_IdAndReviewStatus(Long announcementId, DeliverableReviewStatusEnum status);

    Optional<AnnouncementDeliverable> findFirstByReplaces_IdOrderByIdDesc(Long replacedId);
}
