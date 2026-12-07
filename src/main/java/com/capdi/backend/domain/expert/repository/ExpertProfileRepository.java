package com.capdi.backend.domain.expert.repository;

import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.MembershipGradeEnum;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExpertProfileRepository extends JpaRepository<ExpertProfile, Long> {

    interface VerificationStatusCount {
        VerificationStatusEnum getVerificationStatus();
        Long getProfileCount();
    }

    @Query("select p.verificationStatus as verificationStatus, count(p) as profileCount " +
            "from ExpertProfile p group by p.verificationStatus")
    List<VerificationStatusCount> countGroupedByVerificationStatus();

    @Override
    @EntityGraph(attributePaths = "user")
    Page<ExpertProfile> findAll(Pageable pageable);

    Optional<ExpertProfile> findByUserId(Long userId);

    @EntityGraph(attributePaths = "user")
    List<ExpertProfile> findAllByMembershipGradeInAndVerificationStatusAndIsVerifiedTrue(
            Collection<MembershipGradeEnum> membershipGrades, VerificationStatusEnum verificationStatus);
    List<ExpertProfile> findByUserIdIn(Collection<Long> userIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ExpertProfile p where p.user.id = :userId")
    Optional<ExpertProfile> findByUserIdForUpdate(@Param("userId") Long userId);

    @EntityGraph(attributePaths = "user")
    @Query("""
            select p from ExpertProfile p join p.user u
            where (:status is null or p.verificationStatus = :status)
              and (:keyword is null or trim(:keyword) = ''
                or lower(u.name) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.email) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.phone) like lower(concat('%', trim(:keyword), '%'))
                or lower(p.specialty) like lower(concat('%', trim(:keyword), '%')))
            """)
    Page<ExpertProfile> findForAdmin(@Param("status") VerificationStatusEnum status,
                                     @Param("keyword") String keyword, Pageable pageable);

    @EntityGraph(attributePaths = "user")
    @Query("""
            select p from ExpertProfile p join p.user u
            where (:status is null or p.verificationStatus = :status)
              and (:keyword is null or trim(:keyword) = ''
                or lower(u.name) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.email) like lower(concat('%', trim(:keyword), '%'))
                or lower(u.phone) like lower(concat('%', trim(:keyword), '%'))
                or lower(p.specialty) like lower(concat('%', trim(:keyword), '%')))
            order by p.createdAt desc, p.id desc
            """)
    List<ExpertProfile> findAllForAdmin(@Param("status") VerificationStatusEnum status,
                                         @Param("keyword") String keyword);
    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertProfile p SET p.selectedCount = p.selectedCount + 1, p.updatedAt = :updatedAt " +
            "WHERE p.id = :profileId AND p.verificationStatus = :approved")
    int incrementSelectedCountIfApproved(
            @Param("profileId") Long profileId,
            @Param("approved") VerificationStatusEnum approved,
            @Param("updatedAt") LocalDateTime updatedAt);
}
