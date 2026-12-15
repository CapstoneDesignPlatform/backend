package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.*;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.annotation.JsonNaming;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Getter
@Builder
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public class AnnouncementResponse {

    private Long id;
    private Long userId;
    private Long clientInfoId;
    private String announcementCode;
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
    private BusinessOwnerTypeEnum businessOwnerType;
    private AnnouncementCategoryEnum category;
    private CurrentIndustryStatusEnum currentIndustry;
    private String currentIndustryDetail;
    private String currentLicense;
    private JobTypeEnum jobType;
    private String requiredLicense;
    private BigDecimal capital;
    private BigDecimal capitalScale;
    private DiagnosisReasonEnum diagnosisReason;
    private String diagnosisReasonDetail;
    private AnnouncementStatusEnum status;
    private LocalDateTime createdAt;

    public static AnnouncementResponse from(Announcement announcement) {
        return AnnouncementResponse.builder()
                .id(announcement.getId())
                .userId(announcement.getUser() == null ? null : announcement.getUser().getId())
                .clientInfoId(announcement.getClientInfo().getId())
                .announcementCode(announcement.getAnnouncementCode())
                .title(announcement.getDisplayTitle())
                .industry(announcement.getIndustry())
                .purpose(announcement.getPurpose())
                .businessOwnerType(announcement.getBusinessOwnerType())
                .category(announcement.getCategory())
                .currentIndustry(announcement.getCurrentIndustry())
                .currentIndustryDetail(announcement.getCurrentIndustryDetail())
                .currentLicense(announcement.getCurrentLicense())
                .jobType(announcement.getJobType())
                .requiredLicense(announcement.getRequiredLicense())
                .capital(announcement.getCapital())
                .forestry(announcement.getForestry())
                .nationalHeritage(announcement.getNationalHeritage())
                .pharmaceutical(announcement.getPharmaceutical())
                .fireFighting(announcement.getFireFighting())
                .informationCommunication(announcement.getInformationCommunication())
                .electrical(announcement.getElectrical())
                .capitalScale(announcement.getCapitalScale())
                .diagnosisReason(announcement.getDiagnosisReason())
                .diagnosisReasonDetail(announcement.getDiagnosisReasonDetail())
                .status(announcement.getStatus())
                .createdAt(announcement.getCreatedAt())
                .build();
    }
}
