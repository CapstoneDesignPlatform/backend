package com.capdi.backend.domain.announcement.entity;

import jakarta.validation.constraints.NotNull;

public record InformationCommunicationDetails(
        Boolean operatingBusiness,
        @NotNull RegistrationStatus registrationStatus
) {
    public enum RegistrationStatus { YES, NO, UNKNOWN }
}
