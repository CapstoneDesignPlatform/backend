package com.capdi.backend.domain.client.repository;

import com.capdi.backend.domain.client.entity.ClientAnnouncementFile;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ClientAnnouncementFileRepository extends JpaRepository<ClientAnnouncementFile, Long> {
    long countByOwnerUserIdAndAnnouncementIsNull(Long ownerUserId);
    long countByAnnouncement_Id(Long announcementId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from ClientAnnouncementFile f where f.id in :ids order by f.id")
    List<ClientAnnouncementFile> lockAllByIds(@Param("ids") List<Long> ids);

    @Query("select f from ClientAnnouncementFile f where f.id=:id and f.ownerUserId=:owner")
    Optional<ClientAnnouncementFile> findOwned(@Param("id") Long id, @Param("owner") Long owner);
}
