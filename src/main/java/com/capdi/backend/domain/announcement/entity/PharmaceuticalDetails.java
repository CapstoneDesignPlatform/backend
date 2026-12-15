package com.capdi.backend.domain.announcement.entity;

import jakarta.validation.constraints.NotNull;

public record PharmaceuticalDetails(
        @NotNull RegistrationStatus registrationStatus,
        @NotNull Sector sector,
        AnnouncementCategoryEnum licenseCategory,
        CurrentIndustryStatusEnum operatingIndustry,
        String operatingIndustryName,
        String otherPurpose
) {
    public enum RegistrationStatus { YES, NO, UNKNOWN }

    public enum Sector { DRUG_WHOLESALER, MEDICAL_GAS, RADIOPHARMACEUTICAL }
}
