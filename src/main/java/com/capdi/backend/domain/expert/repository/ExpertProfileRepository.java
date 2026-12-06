package com.capdi.backend.domain.expert.repository;

import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.MembershipGradeEnum;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import com.capdi.backend.domain.expert.entity.VerificationStatusEnum;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ExpertProfileRepository extends JpaRepository<ExpertProfile, Long> {

    @Override
    @EntityGraph(attributePaths = "user")
    Page<ExpertProfile> findAll(Pageable pageable);

    Optional<ExpertProfile> findByUserId(Long userId);
    List<ExpertProfile> findByUserIdIn(Collection<Long> userIds);

    @EntityGraph(attributePaths = "user")
    List<ExpertProfile> findAllByMembershipGradeInAndVerificationStatusAndIsVerifiedTrue(
            Collection<MembershipGradeEnum> membershipGrades,
            VerificationStatusEnum verificationStatus);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE ExpertProfile p SET p.selectedCount = p.selectedCount + 1, p.updatedAt = :updatedAt " +
            "WHERE p.id = :profileId AND p.verificationStatus = :approved")
    int incrementSelectedCountIfApproved(
            @Param("profileId") Long profileId,
            @Param("approved") VerificationStatusEnum approved,
            @Param("updatedAt") LocalDateTime updatedAt);
}
