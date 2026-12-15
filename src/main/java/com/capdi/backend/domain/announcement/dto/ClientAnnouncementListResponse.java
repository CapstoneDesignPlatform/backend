package com.capdi.backend.domain.announcement.dto;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.bid.entity.Bid;
import com.capdi.backend.domain.bid.entity.BidStatusEnum;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

@Getter
@Builder
public class ClientAnnouncementListResponse {

    @JsonProperty("current_announcement")
    private CurrentAnnouncementDto currentAnnouncement;

    @JsonProperty("past_announcements")
    private List<PastAnnouncementDto> pastAnnouncements;

    @Getter
    @Builder
    public static class CurrentAnnouncementDto {

        private Long id;

        @JsonProperty("announcement_code")
        private String announcementCode;

        @JsonProperty("registered_at")
        private LocalDate registeredAt;

        private String title;
        private String industry;
        private String purpose;

        @JsonProperty("business_owner_type")
        private String businessOwnerType;

        @JsonProperty("required_license")
        private String requiredLicense;

        @JsonProperty("capital_scale")
        private BigDecimal capitalScale;

        @JsonProperty("capital")
        private BigDecimal capital;

        private String status;

        @JsonProperty("progress_step")
        private int progressStep;

        @JsonProperty("selection_round")
        private long selectionRound;

        @JsonProperty("progress_step_label")
        private String progressStepLabel;

        private List<BidExpertDto> bids;

        public static CurrentAnnouncementDto from(
                Announcement announcement,
                List<Bid> bids,
                Map<Long, ExpertProfile> expertProfileMap) {

            AnnouncementProgressStepEnum step = announcement.getProgressStep();
            boolean isAfterSelection = step.getStepNumber() >= AnnouncementProgressStepEnum.STEP_4_DIAGNOSIS_STARTED.getStepNumber();

            List<BidExpertDto> bidDtos = bids.stream()
                    .filter(bid -> !isAfterSelection || bid.getStatus() == BidStatusEnum.SELECTED)
                    .map(bid -> BidExpertDto.from(bid, expertProfileMap.get(bid.getExpertUser().getId())))
                    .toList();

            return CurrentAnnouncementDto.builder()
                    .id(announcement.getId())
                    .announcementCode(announcement.getAnnouncementCode())
                    .registeredAt(announcement.getCreatedAt().toLocalDate())
                    .title(announcement.getDisplayTitle())
                    .industry(announcement.getIndustry().getLabel())
                    .purpose(announcement.getPurposeLabel())
                    .businessOwnerType(announcement.getBusinessOwnerType().getLabel())
                    .requiredLicense(announcement.getRequiredLicense())
                    .capitalScale(announcement.getCapitalScale())
                    .capital(announcement.getCapital())
                    .status(announcement.getStatus().name())
                    .progressStep(step.getStepNumber())
                    .selectionRound(announcement.getSelectionRound())
                    .progressStepLabel(step.getLabel())
                    .bids(bidDtos)
                    .build();
        }
    }

    @Getter
    @Builder
    public static class BidExpertDto {

        @JsonProperty("bid_id")
        private Long bidId;

        @JsonProperty("expert_user_id")
        private Long expertUserId;

        @JsonProperty("expert_name")
        private String expertName;

        @JsonProperty("business_name")
        private String businessName;

        @JsonProperty("bid_amount")
        private BigDecimal bidAmount;

        @JsonProperty("final_amount")
        private BigDecimal finalAmount;

        private String status;

        public static BidExpertDto from(Bid bid, ExpertProfile profile) {
            return BidExpertDto.builder()
                    .bidId(bid.getId())
                    .expertUserId(bid.getExpertUser().getId())
                    .expertName(bid.getExpertUser().getName())
                    .businessName(profile != null ? profile.getBusinessName() : null)
                    .bidAmount(bid.getBidAmount())
                    .finalAmount(bid.getFinalAmount())
                    .status(bid.getStatus().name())
                    .build();
        }
    }

    @Getter
    @Builder
    public static class PastAnnouncementDto {

        private Long id;

        @JsonProperty("announcement_code")
        private String announcementCode;

        @JsonProperty("registered_at")
        private LocalDate registeredAt;

        private String title;
        private String industry;

        @JsonProperty("business_owner_type")
        private String businessOwnerType;

        private String purpose;

        @JsonProperty("required_license")
        private String requiredLicense;

        @JsonProperty("capital_scale")
        private BigDecimal capitalScale;

        @JsonProperty("capital")
        private BigDecimal capital;

        private String status;

        @JsonProperty("progress_step")
        private int progressStep;

        @JsonProperty("progress_step_label")
        private String progressStepLabel;

        @JsonProperty("selection_round")
        private long selectionRound;

        @JsonProperty("selected_bid")
        private SelectedBidDto selectedBid;

        public static PastAnnouncementDto from(Announcement announcement, Bid selectedBid, ExpertProfile profile) {
            return PastAnnouncementDto.builder()
                    .id(announcement.getId())
                    .announcementCode(announcement.getAnnouncementCode())
                    .registeredAt(announcement.getCreatedAt().toLocalDate())
                    .title(announcement.getDisplayTitle())
                    .industry(announcement.getIndustry().getLabel())
                    .businessOwnerType(announcement.getBusinessOwnerType().getLabel())
                    .purpose(announcement.getPurposeLabel())
                    .requiredLicense(announcement.getRequiredLicense())
                    .capitalScale(announcement.getCapitalScale())
                    .capital(announcement.getCapital())
                    .status(announcement.getStatus().name())
                    .progressStep(announcement.getProgressStep().getStepNumber())
                    .progressStepLabel(announcement.getProgressStep().getLabel())
                    .selectionRound(announcement.getSelectionRound())
                    .selectedBid(selectedBid != null ? SelectedBidDto.from(selectedBid, profile) : null)
                    .build();
        }
    }

    @Getter
    @Builder
    public static class SelectedBidDto {

        @JsonProperty("expert_user_id")
        private Long expertUserId;

        @JsonProperty("expert_name")
        private String expertName;

        @JsonProperty("business_name")
        private String businessName;

        private String phone;
        private String email;

        @JsonProperty("bid_amount")
        private BigDecimal bidAmount;

        @JsonProperty("final_amount")
        private BigDecimal finalAmount;

        private String result;

        public static SelectedBidDto from(Bid bid, ExpertProfile profile) {
            return SelectedBidDto.builder()
                    .expertUserId(bid.getExpertUser().getId())
                    .expertName(bid.getExpertUser().getName())
                    .businessName(profile != null ? profile.getBusinessName() : null)
                    .phone(bid.getExpertUser().getPhone())
                    .email(bid.getExpertUser().getEmail())
                    .bidAmount(bid.getBidAmount())
                    .finalAmount(bid.getFinalAmount())
                    .result(bid.getStatus().name())
                    .build();
        }
    }
}
