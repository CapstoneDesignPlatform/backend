package com.capdi.backend.domain.jobpost.dto;

import com.capdi.backend.domain.announcement.entity.*;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.client.entity.ClientInfo;
import com.capdi.backend.domain.jobpost.entity.JobPost;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Builder
public class JobPostDetailResponse {

    private Long id;

    @JsonProperty("announcement_code")
    private String announcementCode;

    @JsonProperty("company_id")
    private Long companyId;

    @JsonProperty("company_name")
    private String companyName;

    private String title;
    private IndustryTypeEnum industry;
    private AnnouncementPurposeEnum purpose;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ForestryDetails forestry;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private NationalHeritageDetails nationalHeritage;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private PharmaceuticalDetails pharmaceutical;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private FireFightingDetails fireFighting;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private InformationCommunicationDetails informationCommunication;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private ElectricalDetails electrical;

    @JsonProperty("job_type")
    private JobTypeEnum jobType;

    @JsonProperty("job_type_label")
    private String jobTypeLabel;

    @JsonProperty("business_type")
    private BusinessOwnerTypeEnum businessType;

    private String classification;

    @JsonProperty("required_license")
    private String requiredLicense;

    @JsonProperty("current_industry")
    private CurrentIndustryStatusEnum currentIndustry;

    @JsonProperty("current_industry_detail")
    private String currentIndustryDetail;

    @JsonProperty("current_license")
    private String currentLicense;

    private DiagnosisReasonEnum reason;

    @JsonProperty("diagnosis_reason_detail")
    private String diagnosisReasonDetail;

    private BigDecimal capital;

    @JsonProperty("capital_scale")
    private BigDecimal capitalScale;

    @JsonProperty("bid_count")
    private long bidCount;

    @JsonProperty("posted_at")
    private LocalDateTime postedAt;

    @JsonProperty("created_at")
    private LocalDateTime createdAt;

    @JsonProperty("is_new")
    private boolean isNew;

    private String status;

    @JsonProperty("progress_step")
    private Integer progressStep;

    @JsonProperty("progress_step_label")
    private String progressStepLabel;

    @JsonProperty("service_completion_note")
    private String serviceCompletionNote;

    @JsonProperty("service_completed_at")
    private java.time.LocalDateTime serviceCompletedAt;

    @JsonProperty("service_received_at")
    private java.time.LocalDateTime serviceReceivedAt;

    @JsonProperty("has_my_bid")
    private boolean hasMyBid;

    private CompanyResponse company;

    @JsonProperty("my_bid")
    private MyBidSummaryResponse myBid;

    public static JobPostDetailResponse from(JobPost jobPost, long bidCount) {
        Announcement announcement = jobPost.getAnnouncement();
        ClientInfo clientInfo = jobPost.getClientInfo();

        return JobPostDetailResponse.builder()
                .id(jobPost.getId())
                .announcementCode(announcement == null ? null : announcement.getAnnouncementCode())
                .companyId(clientInfo == null ? null : clientInfo.getId())
                .companyName(clientInfo == null ? null : clientInfo.getCompanyName())
                .title(jobPost.getTitle())
                .industry(announcement == null ? null : announcement.getIndustry())
                .purpose(announcement == null ? null : announcement.getPurpose())
                .forestry(announcement == null ? null : announcement.getForestry())
                .nationalHeritage(announcement == null ? null : announcement.getNationalHeritage())
                .pharmaceutical(announcement == null ? null : announcement.getPharmaceutical())
                .fireFighting(announcement == null ? null : announcement.getFireFighting())
                .informationCommunication(announcement == null ? null : announcement.getInformationCommunication())
                .electrical(announcement == null ? null : announcement.getElectrical())
                .jobType(announcement == null ? null : announcement.getJobType())
                .jobTypeLabel(resolveJobTypeLabel(announcement == null ? null : announcement.getJobType()))
                .businessType(announcement == null ? null : announcement.getBusinessOwnerType())
                .classification(announcement == null
                        ? jobPost.getCategory()
                        : (announcement.getCategory() == null ? null : announcement.getCategory().name()))
                .requiredLicense(announcement == null ? null : announcement.getRequiredLicense())
                .currentIndustry(announcement == null ? null : announcement.getCurrentIndustry())
                .currentIndustryDetail(announcement == null ? null : announcement.getCurrentIndustryDetail())
                .currentLicense(announcement == null ? null : announcement.getCurrentLicense())
                .reason(announcement == null ? null : announcement.getDiagnosisReason())
                .diagnosisReasonDetail(announcement == null ? null : announcement.getDiagnosisReasonDetail())
                .capital(announcement == null ? null : announcement.getCapital())
                .capitalScale(announcement == null ? null : announcement.getCapitalScale())
                .bidCount(bidCount)
                .postedAt(jobPost.getCreatedAt())
                .createdAt(jobPost.getCreatedAt())
                .isNew(isNew(jobPost.getCreatedAt()))
                .status(jobPost.getStatus() == null ? null : jobPost.getStatus().name())
                .progressStep(announcement == null || announcement.getProgressStep() == null
                        ? null : announcement.getProgressStep().getStepNumber())
                .progressStepLabel(announcement == null || announcement.getProgressStep() == null
                        ? null : announcement.getProgressStep().getLabel())
                .serviceCompletionNote(announcement == null ? null : announcement.getServiceCompletionNote())
                .serviceCompletedAt(announcement == null ? null : announcement.getServiceCompletedAt())
                .serviceReceivedAt(announcement == null ? null : announcement.getServiceReceivedAt())
                .hasMyBid(false)
                .company(CompanyResponse.from(clientInfo))
                .myBid(null)
                .build();
    }

    public static JobPostDetailResponse from(Announcement announcement, long bidCount, Bid myBid) {
        ClientInfo clientInfo = announcement.getClientInfo();

        return JobPostDetailResponse.builder()
                .id(announcement.getId())
                .announcementCode(announcement.getAnnouncementCode())
                .companyId(clientInfo == null ? null : clientInfo.getId())
                .companyName(clientInfo == null ? null : clientInfo.getCompanyName())
                .title(announcement.getDisplayTitle())
                .industry(announcement.getIndustry())
                .jobType(announcement.getJobType())
                .jobTypeLabel(resolveJobTypeLabel(announcement.getJobType()))
                .businessType(announcement.getBusinessOwnerType())
                .classification(announcement.getCategory() == null ? null : announcement.getCategory().name())
                .requiredLicense(announcement.getRequiredLicense())
                .currentIndustry(announcement.getCurrentIndustry())
                .currentIndustryDetail(announcement.getCurrentIndustryDetail())
                .currentLicense(announcement.getCurrentLicense())
                .reason(announcement.getDiagnosisReason())
                .diagnosisReasonDetail(announcement.getDiagnosisReasonDetail())
                .capital(announcement.getCapital())
                .purpose(announcement.getPurpose())
                .forestry(announcement.getForestry())
                .nationalHeritage(announcement.getNationalHeritage())
                .pharmaceutical(announcement.getPharmaceutical())
                .fireFighting(announcement.getFireFighting())
                .informationCommunication(announcement.getInformationCommunication())
                .electrical(announcement.getElectrical())
                .capitalScale(announcement.getCapitalScale())
                .bidCount(bidCount)
                .postedAt(announcement.getCreatedAt())
                .createdAt(announcement.getCreatedAt())
                .isNew(isNew(announcement.getCreatedAt()))
                .status(announcement.getStatus().name())
                .progressStep(announcement.getProgressStep().getStepNumber())
                .progressStepLabel(announcement.getProgressStep().getLabel())
                .serviceCompletionNote(announcement.getServiceCompletionNote())
                .serviceCompletedAt(announcement.getServiceCompletedAt())
                .serviceReceivedAt(announcement.getServiceReceivedAt())
                .hasMyBid(myBid != null)
                .company(CompanyResponse.from(clientInfo))
                .myBid(myBid == null ? null : MyBidSummaryResponse.from(myBid))
                .build();
    }

    private static String resolveJobTypeLabel(JobTypeEnum jobType) {
        if (jobType == null) {
            return null;
        }

        return switch (jobType) {
            case LICENSE -> "필요 면허";
            case SURVEY -> "실태 조사";
            case PERIODIC_REPORT -> "등록기준 신고";
            case ETC -> "기타";
        };
    }

    private static boolean isNew(LocalDateTime postedAt) {
        return postedAt != null && postedAt.isAfter(LocalDateTime.now().minusDays(3));
    }

    @Getter
    @Builder
    public static class CompanyResponse {

        private Long id;
        private String name;
        private String representative;
        private String location;

        private static CompanyResponse from(ClientInfo clientInfo) {
            if (clientInfo == null) {
                return null;
            }

            return CompanyResponse.builder()
                    .id(clientInfo.getId())
                    .name(clientInfo.getCompanyName())
                    .representative(clientInfo.getRepresentativeName())
                    .location(clientInfo.getAddress())
                    .build();
        }
    }

    @Getter
    @Builder
    public static class MyBidSummaryResponse {

        private Long id;

        @JsonProperty("bid_amount")
        private BigDecimal bidAmount;

        private String status;

        @JsonProperty("submitted_at")
        private LocalDateTime submittedAt;

        private static MyBidSummaryResponse from(Bid bid) {
            return MyBidSummaryResponse.builder()
                    .id(bid.getId())
                    .bidAmount(bid.getBidAmount())
                    .status(bid.getStatus().name())
                    .submittedAt(bid.getSubmittedAt())
                    .build();
        }
    }
}
