package com.capdi.backend.domain.admin.dto;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.announcement.entity.AnnouncementProgressStepEnum;
import com.capdi.backend.domain.announcement.entity.AnnouncementStatusEnum;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class AdminAnnouncementSummaryResponse {

    private Long id;
    private String announcementCode;
    private String companyName;
    private String clientName;
    private String membershipType;
    private String businessNumber;
    private String clientContact;
    private String purpose;
    private String title;
    private String industry;
    private AnnouncementStatusEnum status;
    private AnnouncementProgressStepEnum progressStep;
    private int bidCount;
    private LocalDateTime createdAt;

    public static AdminAnnouncementSummaryResponse from(Announcement announcement, int bidCount) {
        return AdminAnnouncementSummaryResponse.builder()
                .id(announcement.getId())
                .announcementCode(announcement.getAnnouncementCode())
                .companyName(announcement.getClientInfo().getCompanyName())
                .clientName(announcement.getClientInfo().getRepresentativeName())
                .membershipType(announcement.isGuest() ? "비회원" : "회원")
                .businessNumber(displayBusinessNumber(announcement.getClientInfo().getBusinessNumber()))
                .clientContact(announcement.getClientInfo().getContact())
                .purpose(announcement.getPurpose() == null ? null : announcement.getPurpose().name())
                .title(announcement.getDisplayTitle())
                .industry(announcement.getIndustry().name())
                .status(announcement.getStatus())
                .progressStep(announcement.getProgressStep())
                .bidCount(bidCount)
                .createdAt(announcement.getCreatedAt())
                .build();
    }

    private static String displayBusinessNumber(String businessNumber) {
        return businessNumber == null || businessNumber.isBlank() ? "-" : businessNumber;
    }
}
