package com.capdi.backend.domain.announcement.repository;

import com.capdi.backend.domain.announcement.entity.AnnouncementDeliverable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AnnouncementDeliverableRepository extends JpaRepository<AnnouncementDeliverable, Long> {
    List<AnnouncementDeliverable> findAllByAnnouncement_IdOrderByIdAsc(Long announcementId);
    Optional<AnnouncementDeliverable> findByIdAndAnnouncement_Id(Long id, Long announcementId);
    boolean existsByFile_Id(Long fileId);
    long countByAnnouncement_Id(Long announcementId);
}
