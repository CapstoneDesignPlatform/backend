package com.capdi.backend.domain.announcement.entity;

import jakarta.validation.constraints.NotNull;

import java.util.Set;

public record FireFightingDetails(
        @NotNull RegistrationStatus registrationStatus,
        @NotNull ContractorType contractorType,
        Set<@NotNull Field> fields,
        AnnouncementCategoryEnum licenseCategory,
        CurrentIndustryStatusEnum operatingIndustry,
        String operatingIndustryName,
        String otherPurpose
) {
    public enum RegistrationStatus { YES, NO, UNKNOWN }
    public enum ContractorType { SPECIALIZED, GENERAL }
    public enum Field { MECHANICAL, ELECTRICAL }
}
