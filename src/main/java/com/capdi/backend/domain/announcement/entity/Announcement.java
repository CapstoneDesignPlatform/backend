package com.capdi.backend.domain.announcement.entity;

import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.user.entity.User;
import com.capdi.backend.global.entity.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;

@Entity
@Table(name = "announcement")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Builder
public class Announcement extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;  // 비회원이면 null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "client_info_id", nullable = false)
    private ClientInfo clientInfo;

    @Column(name = "announcement_code", nullable = false, unique = true, length = 50)
    private String announcementCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private IndustryTypeEnum industry;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private AnnouncementPurposeEnum purpose;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private ForestryDetails forestry;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "national_heritage", columnDefinition = "json")
    private NationalHeritageDetails nationalHeritage;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private PharmaceuticalDetails pharmaceutical;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "fire_fighting", columnDefinition = "json")
    private FireFightingDetails fireFighting;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "information_communication", columnDefinition = "json")
    private InformationCommunicationDetails informationCommunication;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "json")
    private ElectricalDetails electrical;

    @Enumerated(EnumType.STRING)
    @Column(name = "business_owner_type", nullable = false, length = 50)
    private BusinessOwnerTypeEnum businessOwnerType;

    // 필요 면허 탭 전용 (실태조사는 null)
    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private AnnouncementCategoryEnum category;

    // 필요 면허 탭 전용
    @Enumerated(EnumType.STRING)
    @Column(name = "current_industry", length = 50)
    private CurrentIndustryStatusEnum currentIndustry;

    // 건설업관련/비건설업관련 선택 시 상세 내용
    @Column(name = "current_industry_detail", columnDefinition = "TEXT")
    private String currentIndustryDetail;

    // 실태 조사 탭 전용 (보유 면허)
    @Column(name = "current_license", length = 100)
    private String currentLicense;

    // purpose → jobType 자동 매핑
    @Enumerated(EnumType.STRING)
    @Column(name = "job_type", nullable = false, length = 30)
    private JobTypeEnum jobType;

    // 필요 면허 탭 전용 (필요한 면허)
    @Column(name = "required_license", columnDefinition = "TEXT")
    private String requiredLicense;

    @Column(name = "capital", precision = 15, scale = 2, nullable = false)
    private BigDecimal capital;  // 자본금 (억원 단위)

    @Column(name = "capital_scale", precision = 15, scale = 2)
    private BigDecimal capitalScale;  // 자본규모 (억원 단위, 창업예정이면 null)

    // 기타 탭 전용
    @Enumerated(EnumType.STRING)
    @Column(name = "diagnosis_reason", length = 50)
    private DiagnosisReasonEnum diagnosisReason;

    @Column(name = "diagnosis_reason_detail", columnDefinition = "TEXT")
    private String diagnosisReasonDetail;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AnnouncementStatusEnum status = AnnouncementStatusEnum.ACTIVE;

    @Builder.Default
    @Enumerated(EnumType.STRING)
    @Column(name = "progress_step", nullable = false, length = 50)
    private AnnouncementProgressStepEnum progressStep = AnnouncementProgressStepEnum.STEP_1_REGISTERED;

    @Column(name = "selection_round", nullable = false)
    private long selectionRound;

    @Column(name = "open_reminder_sent_at")
    private java.time.LocalDateTime openReminderSentAt;

    @Column(name = "service_completed_at")
    private java.time.LocalDateTime serviceCompletedAt;

    @Column(name = "service_completion_note", length = 1000)
    private String serviceCompletionNote;

    @Column(name = "service_received_at")
    private java.time.LocalDateTime serviceReceivedAt;

    public long nextSelectionRound() {
        return ++selectionRound;
    }

    public void updateStatus(AnnouncementStatusEnum newStatus) {
        this.status = newStatus;
    }

    public void updateProgressStep(AnnouncementProgressStepEnum newStep) {
        this.progressStep = newStep;
    }

    public void markServiceCompleted(String note, java.time.LocalDateTime completedAt) {
        this.serviceCompletionNote = note;
        this.serviceCompletedAt = completedAt;
        this.progressStep = AnnouncementProgressStepEnum.STEP_5_SERVICE_PERFORMED;
    }

    public void markServiceReceived(java.time.LocalDateTime receivedAt) {
        this.serviceReceivedAt = receivedAt;
        this.progressStep = AnnouncementProgressStepEnum.STEP_6_RECEIVED;
    }

    public boolean isOwnedBy(Long userId) {
        return this.user != null && this.user.getId().equals(userId);
    }

    public boolean isGuest() {
        return this.user == null && this.clientInfo.getUser() == null;
    }

    public boolean isGuestOwnedBy(String verifiedPhone) {
        return isGuest() && com.capdi.backend.global.util.PhoneNumbers.sameNumber(clientInfo.getContact(), verifiedPhone);
    }

    public String getPurposeLabel() {
        return purpose == null ? null : purpose.getLabel();
    }

    public String getDisplayTitle() {
        if (industry == IndustryTypeEnum.INFORMATION_COMMUNICATION && purpose == null) {
            return industry.getLabel() + " 진단";
        }
        return industry.getLabel() + " " + purpose.getLabel();
    }
}
