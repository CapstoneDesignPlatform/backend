package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.FireFightingDetails;
import com.capdi.backend.domain.announcement.entity.ElectricalDetails;
import com.capdi.backend.domain.announcement.entity.InformationCommunicationDetails;
import com.capdi.backend.domain.announcement.entity.ForestryDetails;
import com.capdi.backend.domain.announcement.entity.NationalHeritageDetails;
import com.capdi.backend.domain.announcement.entity.PharmaceuticalDetails;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class AdminAnnouncementDetailResponse {

    private Long id;
    private String announcementCode;
    private String companyName;
    private String clientName;
    private String clientContact;
    private String businessNumber;
    private String address;
    private String email;
    private String purpose;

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
    private String title;
    private String industry;
    private String businessOwnerType;
    private String requiredLicense;
    private BigDecimal capital;
    private BigDecimal capitalScale;
    private AnnouncementStatusEnum status;
    private AnnouncementProgressStepEnum progressStep;
    private LocalDateTime createdAt;
    private List<BidSummary> bids;

    @Getter
    @Builder
    public static class BidSummary {
        private Long bidId;
        private String expertName;
        private String expertCompany;
        private String expertContact;
        private BigDecimal bidAmount;
        private String bidStatus;
        private LocalDateTime submittedAt;

        public static BidSummary from(Bid bid, ExpertProfile profile) {
            return BidSummary.builder()
                    .bidId(bid.getId())
                    .expertName(bid.getExpertUser().getName())
                    .expertCompany(profile == null ? null : profile.getBusinessName())
                    .expertContact(bid.getExpertUser().getPhone())
                    .bidAmount(bid.getBidAmount())
                    .bidStatus(bid.getStatus().name())
                    .submittedAt(bid.getSubmittedAt())
                    .build();
        }
    }

    public static AdminAnnouncementDetailResponse from(Announcement announcement, List<Bid> bids,
                                                       Map<Long, ExpertProfile> profilesByUserId) {
        return AdminAnnouncementDetailResponse.builder()
                .id(announcement.getId())
                .announcementCode(announcement.getAnnouncementCode())
                .companyName(announcement.getClientInfo().getCompanyName())
                .clientName(announcement.getClientInfo().getRepresentativeName())
                .clientContact(announcement.getClientInfo().getContact())
                .businessNumber(announcement.getClientInfo().getBusinessNumber())
                .address(announcement.getClientInfo().getAddress())
                .email(announcement.isGuest() ? "-" : announcement.getClientInfo().getEmail())
                .purpose(announcement.getPurpose() == null ? null : announcement.getPurpose().name())
                .title(announcement.getDisplayTitle())
                .industry(announcement.getIndustry().name())
                .businessOwnerType(announcement.getBusinessOwnerType().name())
                .requiredLicense(announcement.getRequiredLicense())
                .capital(announcement.getCapital())
                .forestry(announcement.getForestry())
                .nationalHeritage(announcement.getNationalHeritage())
                .pharmaceutical(announcement.getPharmaceutical())
                .fireFighting(announcement.getFireFighting())
                .informationCommunication(announcement.getInformationCommunication())
                .electrical(announcement.getElectrical())
                .capitalScale(announcement.getCapitalScale())
                .status(announcement.getStatus())
                .progressStep(announcement.getProgressStep())
                .createdAt(announcement.getCreatedAt())
                .bids(bids.stream().map(bid -> BidSummary.from(bid, profilesByUserId.get(bid.getExpertUser().getId()))).toList())
                .build();
    }
}
