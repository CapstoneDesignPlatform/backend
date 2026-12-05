package com.capdi.backend.domain.announcement.entity;

import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import java.time.LocalDateTime;

@Entity
@Table(name = "announcement_deliverables", uniqueConstraints = {
        @UniqueConstraint(name = "uk_announcement_deliverables_file", columnNames = "file_id")
}, indexes = {
        @Index(name = "idx_announcement_deliverables_announcement", columnList = "announcement_id, id")
})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class AnnouncementDeliverable extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "announcement_id", nullable = false)
    private Announcement announcement;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "file_id", nullable = false)
    private ExpertFile file;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "uploaded_by_user_id", nullable = false)
    private User uploadedBy;

    @Enumerated(EnumType.STRING)
    @Column(name = "document_type", nullable = false, length = 40)
    private ServiceDeliverableTypeEnum documentType;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "review_status", nullable = false, length = 30)
    private DeliverableReviewStatusEnum reviewStatus = DeliverableReviewStatusEnum.DRAFT;

    @Builder.Default
    @Column(name = "revision_no", nullable = false)
    private int revisionNo = 1;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "replaces_deliverable_id")
    private AnnouncementDeliverable replaces;

    @Column(name = "withdrawn_at")
    private LocalDateTime withdrawnAt;

    public void submitForReview() {
        if (reviewStatus == DeliverableReviewStatusEnum.DRAFT) {
            reviewStatus = DeliverableReviewStatusEnum.PENDING_REVIEW;
        }
    }

    public void requestRevision() {
        reviewStatus = DeliverableReviewStatusEnum.REVISION_REQUESTED;
    }

    public void accept() {
        reviewStatus = DeliverableReviewStatusEnum.ACCEPTED;
    }

    public void supersede() {
        reviewStatus = DeliverableReviewStatusEnum.SUPERSEDED;
    }

    public void withdraw(LocalDateTime at) {
        reviewStatus = DeliverableReviewStatusEnum.WITHDRAWN;
        withdrawnAt = at;
    }
}
