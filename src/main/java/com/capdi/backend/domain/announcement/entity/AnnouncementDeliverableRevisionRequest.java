package com.capdi.backend.domain.announcement.entity;

import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Entity
@Table(name = "announcement_deliverable_revision_requests", indexes = {
        @Index(name = "idx_deliverable_revision_request_deliverable", columnList = "deliverable_id, id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class AnnouncementDeliverableRevisionRequest extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "deliverable_id", nullable = false)
    private AnnouncementDeliverable deliverable;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "requested_by_user_id")
    private User requestedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "requester_type", nullable = false, length = 20)
    private RevisionRequesterTypeEnum requesterType;

    @Column(nullable = false, length = 1000)
    private String message;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RevisionRequestStatusEnum status = RevisionRequestStatusEnum.OPEN;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replacement_deliverable_id")
    private AnnouncementDeliverable replacementDeliverable;

    @Column(name = "resolved_at")
    private LocalDateTime resolvedAt;

    public void markResubmitted(AnnouncementDeliverable replacement, LocalDateTime at) {
        status = RevisionRequestStatusEnum.RESUBMITTED;
        replacementDeliverable = replacement;
        resolvedAt = at;
    }

    public void resolve(LocalDateTime at) {
        status = RevisionRequestStatusEnum.RESOLVED;
        resolvedAt = at;
    }
}
