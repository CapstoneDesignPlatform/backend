package com.capdi.backend.domain.announcement.repository;

import com.capdi.backend.domain.announcement.entity.Announcement;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import java.util.List;

import java.util.Optional;

public interface AnnouncementRepository extends JpaRepository<Announcement, Long> {

    Optional<Announcement> findByAnnouncementCode(String announcementCode);

    // fetch-join so the non-transactional reminder job can resolve the recipient without LazyInitializationException
    @EntityGraph(attributePaths = {"user", "clientInfo"})
    List<Announcement> findAllByStatusAndProgressStepAndCreatedAtBeforeAndOpenReminderSentAtIsNull(
            AnnouncementStatusEnum status, AnnouncementProgressStepEnum step, java.time.LocalDateTime before);

    @Modifying
    @Transactional
    @Query("update Announcement a set a.openReminderSentAt = :now where a.id = :id and a.openReminderSentAt is null and a.status = :status")
    int markOpenReminderSent(@Param("id") Long id, @Param("now") java.time.LocalDateTime now, @Param("status") AnnouncementStatusEnum status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Announcement a WHERE a.announcementCode = :code")
    Optional<Announcement> findByAnnouncementCodeWithLock(@Param("code") String code);

    List<Announcement> findAllByClientInfo(ClientInfo clientInfo);
    boolean existsByClientInfoAndIdNot(ClientInfo clientInfo, Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM Announcement a WHERE a.clientInfo = :clientInfo AND a.status = :status")
    List<Announcement> findAllByClientInfoAndStatusWithLock(
            @Param("clientInfo") ClientInfo clientInfo,
            @Param("status") AnnouncementStatusEnum status);
    Page<Announcement> findAllByStatus(AnnouncementStatusEnum status, Pageable pageable);

    @EntityGraph(attributePaths = {"clientInfo", "user"})
    @Query("""
            select a from Announcement a join a.clientInfo ci
            where (:status is null or a.status = :status)
              and (:keyword is null or trim(:keyword) = ''
                or lower(a.announcementCode) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.companyName) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.representativeName) like lower(concat('%', trim(:keyword), '%')))
            """)
    Page<Announcement> findForAdmin(@Param("status") AnnouncementStatusEnum status,
                                     @Param("keyword") String keyword, Pageable pageable);

    @EntityGraph(attributePaths = {"clientInfo", "user"})
    @Query("""
            select a from Announcement a join a.clientInfo ci
            where (:status is null or a.status = :status)
              and (:keyword is null or trim(:keyword) = ''
                or lower(a.announcementCode) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.companyName) like lower(concat('%', trim(:keyword), '%'))
                or lower(ci.representativeName) like lower(concat('%', trim(:keyword), '%')))
            order by a.createdAt desc, a.id desc
            """)
    List<Announcement> findAllForAdmin(@Param("status") AnnouncementStatusEnum status,
                                        @Param("keyword") String keyword);

    List<Announcement> findAllByClientInfoOrderByCreatedAtDesc(ClientInfo clientInfo);

    @Query(value = "SELECT a.* FROM announcement a JOIN client_info c ON c.id = a.client_info_id "
            + "WHERE a.user_id IS NULL AND c.user_id IS NULL "
            + "AND REGEXP_REPLACE(c.contact, '[^0-9]', '') = :digits ORDER BY a.created_at DESC", nativeQuery = true)
    List<Announcement> findAllGuestByContactDigits(@Param("digits") String digits);
}
