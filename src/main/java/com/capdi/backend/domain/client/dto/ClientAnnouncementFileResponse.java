package com.capdi.backend.domain.client.dto;

import com.capdi.backend.domain.client.entity.ClientAnnouncementFile;
import java.time.LocalDateTime;

public record ClientAnnouncementFileResponse(Long fileId, String fileName, long size,
                                             String contentType, boolean attached,
                                             LocalDateTime uploadedAt) {
    public static ClientAnnouncementFileResponse from(ClientAnnouncementFile file) {
        return new ClientAnnouncementFileResponse(file.getId(), file.getOriginalName(), file.getFileSize(),
                file.getMimeType().getMimeType(), file.getAnnouncement() != null, file.getCreatedAt());
    }
}
