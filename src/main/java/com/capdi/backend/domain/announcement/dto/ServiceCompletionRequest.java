package com.capdi.backend.domain.announcement.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record ServiceCompletionRequest(
        @NotBlank @Size(max = 1000) String completionNote
) {
}
