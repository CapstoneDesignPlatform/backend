package com.capdi.backend.domain.client.service;

import com.capdi.backend.domain.announcement.entity.Announcement;
import com.capdi.backend.domain.client.dto.ClientAnnouncementFileResponse;
import com.capdi.backend.domain.client.entity.ClientAnnouncementFile;
import com.capdi.backend.domain.client.repository.ClientAnnouncementFileRepository;
import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.domain.expert.util.PdfSecurityValidator;
import com.capdi.backend.domain.user.repository.UserRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClientAnnouncementFileService {
    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    public static final int MAX_FILES_PER_ANNOUNCEMENT = 5;
    private final ClientAnnouncementFileRepository files;
    private final UserRepository users;
    private final ClientAnnouncementFileStorage storage;
    private final PdfSecurityValidator pdfSecurityValidator;

    @Transactional
    public ClientAnnouncementFileResponse upload(Long ownerId, MultipartFile upload) {
        if (ownerId == null) throw new CustomException(ErrorCode.UNAUTHORIZED);
        users.findByIdForUpdate(ownerId).orElseThrow(() -> new CustomException(ErrorCode.UNAUTHORIZED));
        if (upload == null || upload.isEmpty()) throw new CustomException(ErrorCode.INVALID_INPUT);
        if (upload.getSize() > MAX_FILE_BYTES) throw new CustomException(ErrorCode.CLIENT_FILE_TOO_LARGE);
        String original = upload.getOriginalFilename();
        if (original == null || original.isBlank() || original.length() > 255
                || original.contains("..") || original.contains("/") || original.contains("\\")
                || original.chars().anyMatch(Character::isISOControl)) throw new CustomException(ErrorCode.INVALID_INPUT);
        if (files.countByOwnerUserIdAndAnnouncementIsNull(ownerId) >= MAX_FILES_PER_ANNOUNCEMENT)
            throw new CustomException(ErrorCode.CLIENT_FILE_LIMIT_REACHED);
        MimeTypeEnum mime;
        try { mime = MimeTypeEnum.from(upload.getContentType(), original); }
        catch (IllegalArgumentException ex) { throw new CustomException(ErrorCode.INVALID_INPUT); }
        validateSignature(upload, mime);
        if (mime == MimeTypeEnum.PDF) pdfSecurityValidator.validate(upload);
        Path saved = null;
        try {
            saved = storage.write(upload);
            Path finalSaved = saved;
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int status) {
                    if (status != STATUS_COMMITTED) storage.delete(finalSaved);
                }
            });
            ClientAnnouncementFile file = files.saveAndFlush(new ClientAnnouncementFile(ownerId,
                    original, saved.getFileName().toString(), saved.toString(), upload.getSize(), mime));
            return ClientAnnouncementFileResponse.from(file);
        } catch (IOException ex) {
            if (saved != null) storage.delete(saved);
            throw new CustomException(ErrorCode.FILE_STORAGE_FAILED);
        }
    }

    @Transactional
    public void attachToAnnouncement(Long ownerId, Announcement announcement, List<Long> requestedIds) {
        if (requestedIds == null || requestedIds.isEmpty()) return;
        if (requestedIds.size() > MAX_FILES_PER_ANNOUNCEMENT
                || requestedIds.stream().anyMatch(id -> id == null || id <= 0)
                || requestedIds.stream().distinct().count() != requestedIds.size())
            throw new CustomException(ErrorCode.INVALID_INPUT);
        List<ClientAnnouncementFile> selected = files.lockAllByIds(requestedIds);
        if (selected.size() != requestedIds.size()) throw new CustomException(ErrorCode.NOT_FOUND);
        if (selected.stream().anyMatch(file -> !file.getOwnerUserId().equals(ownerId)))
            throw new CustomException(ErrorCode.FORBIDDEN);
        if (selected.stream().anyMatch(file -> file.getAnnouncement() != null))
            throw new CustomException(ErrorCode.CLIENT_FILE_ALREADY_ATTACHED);
        selected.forEach(file -> file.attach(announcement));
    }

    public Download download(Long ownerId, Long fileId) {
        if (ownerId == null) throw new CustomException(ErrorCode.UNAUTHORIZED);
        ClientAnnouncementFile file = files.findOwned(fileId, ownerId)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        try {
            Path path = storage.resolveStoredPath(file.getFilePath());
            if (!Files.isRegularFile(path) || !Files.isReadable(path)) throw new CustomException(ErrorCode.NOT_FOUND);
            Resource resource = new UrlResource(path.toUri());
            return new Download(resource, file.getOriginalName(), file.getMimeType().getMimeType());
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof CustomException custom) throw custom;
            throw new CustomException(ErrorCode.NOT_FOUND);
        }
    }

    @Transactional
    public void deleteUnattached(Long ownerId, Long fileId) {
        ClientAnnouncementFile file = files.findOwned(fileId, ownerId)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        if (file.getAnnouncement() != null) throw new CustomException(ErrorCode.CLIENT_FILE_ALREADY_ATTACHED);
        Path path = storage.resolveStoredPath(file.getFilePath());
        files.delete(file);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() { storage.delete(path); }
        });
    }

    private void validateSignature(MultipartFile file, MimeTypeEnum mime) {
        try (var in = file.getInputStream()) {
            byte[] h = in.readNBytes(8);
            boolean valid = switch (mime) {
                case PDF -> h.length >= 4 && h[0] == '%' && h[1] == 'P' && h[2] == 'D' && h[3] == 'F';
                case JPG -> h.length >= 3 && (h[0] & 0xff) == 0xff && (h[1] & 0xff) == 0xd8 && (h[2] & 0xff) == 0xff;
                case PNG -> h.length >= 8 && (h[0] & 0xff) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G'
                        && h[4] == 0x0d && h[5] == 0x0a && h[6] == 0x1a && h[7] == 0x0a;
            };
            if (!valid) throw new CustomException(ErrorCode.INVALID_INPUT);
        } catch (IOException ex) { throw new CustomException(ErrorCode.INVALID_INPUT); }
    }

    public record Download(Resource resource, String originalName, String mimeType) { }
}
