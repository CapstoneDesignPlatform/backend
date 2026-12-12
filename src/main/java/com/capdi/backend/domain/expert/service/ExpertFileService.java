package com.capdi.backend.domain.expert.service;

import org.springframework.transaction.annotation.Propagation;

import com.capdi.backend.domain.expert.dto.ExpertFileOcrResponse;

import com.capdi.backend.domain.expert.entity.OcrStatusEnum;

import com.capdi.backend.domain.expert.client.OcrProvider;
import com.capdi.backend.domain.expert.dto.ExpertFileDownloadUrlResponse;
import com.capdi.backend.domain.expert.dto.ExpertFileUploadResponse;
import com.capdi.backend.domain.expert.entity.ExpertFile;
import com.capdi.backend.domain.expert.entity.ExpertProfile;
import com.capdi.backend.domain.expert.entity.FileTypeEnum;
import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.domain.expert.repository.BusinessRegistrationInfoRepository;
import com.capdi.backend.domain.expert.repository.BusinessVerificationRepository;
import com.capdi.backend.domain.expert.repository.ExpertCertificateRepository;
import com.capdi.backend.domain.expert.repository.ExpertFileRepository;
import com.capdi.backend.domain.expert.repository.ExpertProfileRepository;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import com.capdi.backend.domain.expert.util.FileVerificationUtil;
import com.capdi.backend.domain.expert.util.PdfSecurityValidator;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.Paths;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
@Slf4j
public class ExpertFileService {

    private static final int MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB

    private final ExpertFileRepository expertFileRepository;
    private final ExpertProfileRepository expertProfileRepository;
    private final ExpertCertificateRepository expertCertificateRepository;
    private final BusinessRegistrationInfoRepository businessRegistrationInfoRepository;
    private final BusinessVerificationRepository businessVerificationRepository;
    private final OcrProvider ocrProvider;
    private final FileVerificationUtil fileVerificationUtil;
    private final PdfSecurityValidator pdfSecurityValidator;
    private final ExpertFileStorage expertFileStorage;
    private final ExpertOcrPersistenceService ocrPersistence;

    @Transactional
    public ExpertFileUploadResponse uploadFile(Long loginUserId, MultipartFile file, String purpose) {

        log.info("[FILE UPLOAD] START filename={}, contentType={}, size={}, purpose={}",
                file != null ? file.getOriginalFilename() : null,
                file != null ? file.getContentType() : null,
                file != null ? file.getSize() : null,
                purpose);

        validateUploadRequest(file, purpose);
        log.info("[FILE UPLOAD] 1. validateUploadRequest PASS");

        ExpertProfile expertProfile = getMyExpertProfile(loginUserId);
        log.info("[FILE UPLOAD] 2. getMyExpertProfile PASS");

        MimeTypeEnum mimeType = parseMimeType(file);
        log.info("[FILE UPLOAD] 3. parseMimeType PASS: {}", mimeType);

        validateFileSignature(file, mimeType);
        log.info("[FILE UPLOAD] 4. validateFileSignature PASS");

        if (mimeType == MimeTypeEnum.PDF) {
            pdfSecurityValidator.validate(file);
            log.info("[FILE UPLOAD] 5. PdfSecurityValidator PASS");
        }

        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new CustomException(ErrorCode.INTERNAL_SERVER_ERROR);
        }

        Path savePath = null;
        try {
            String originalName = file.getOriginalFilename();
            savePath = expertFileStorage.create(originalName);
            registerUploadCleanup(savePath);
            expertFileStorage.write(file, savePath);

            log.info("[FILE UPLOAD] 6. Physical file save PASS: {}", savePath);

            ExpertFile expertFile = ExpertFile.builder()
                    .expertProfile(expertProfile)
                    .originalName(originalName)
                    .storedName(savePath.getFileName().toString())
                    .filePath(savePath.toString())
                    .fileSize(file.getSize())
                    .mimeType(mimeType)
                    .fileType(parseFileType(purpose))
                    .build();

            ExpertFile savedFile = expertFileRepository.save(expertFile);
            expertFileRepository.flush();

            log.info("[FILE UPLOAD] 7. DB save PASS: fileId={}", savedFile.getId());

            return ExpertFileUploadResponse.from(savedFile);

        } catch (IOException e) {
            if (savePath != null) {
                expertFileStorage.deleteQuietly(savePath);
            }
            log.error("Failed to store uploaded file", e);
            CustomException failure = new CustomException(ErrorCode.FILE_STORAGE_FAILED);
            failure.initCause(e);
            throw failure;
        }
    }

    private void registerUploadCleanup(Path path) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status == STATUS_ROLLED_BACK) {
                    expertFileStorage.deleteQuietly(path);
                } else if (status == STATUS_UNKNOWN) {
                    log.error("Upload transaction outcome unknown; retaining file for reconciliation. path={}", path);
                }
            }
        });
    }
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void runOcr(Long loginUserId, Long fileId) {
        var attempt = ocrPersistence.start(loginUserId, fileId);
        String text;
        try {
            text = ocrProvider.requestOcr(attempt.path(), attempt.mimeType());
        } catch (Exception failure) {
            ErrorCode code = failure instanceof CustomException custom
                    && custom.getErrorCode() == ErrorCode.OCR_TIMEOUT ? ErrorCode.OCR_TIMEOUT : ErrorCode.OCR_FAILED;
            try {
                ocrPersistence.finish(loginUserId, attempt, null,
                        OcrStatusEnum.FAILED, code);
            } catch (Exception persistenceFailure) {
                log.warn("Could not persist OCR failure. fileId={}", fileId);
            }
            throw new CustomException(code);
        }
        boolean empty = text == null || text.isBlank();
        ocrPersistence.finish(loginUserId, attempt, text, empty
                ? OcrStatusEnum.EMPTY
                : OcrStatusEnum.SUCCEEDED, empty ? ErrorCode.OCR_EMPTY : null);
        if (empty) throw new CustomException(ErrorCode.OCR_EMPTY);
    }

    public ExpertFileOcrResponse getOcrStatus(Long loginUserId, Long fileId) {
        return ocrPersistence.status(loginUserId, fileId);
    }

    public ExpertFileDownloadUrlResponse getDownloadUrl(Long loginUserId, Long fileId) {
        ExpertProfile expertProfile = getMyExpertProfile(loginUserId);
        ExpertFile expertFile = getOwnedFile(fileId, expertProfile);
        return ExpertFileDownloadUrlResponse.from(expertFile);
    }

    public Resource downloadFile(Long loginUserId, Long fileId) {
        return readableResource(getOwnedFile(fileId, getMyExpertProfile(loginUserId)));
    }

    public DocumentDownload downloadOwnedDocument(Long loginUserId, Long fileId) {
        ExpertProfile expertProfile = getMyExpertProfile(loginUserId);
        ExpertFile file = getOwnedFile(fileId, expertProfile);
        return new DocumentDownload(readableResource(file), file.getOriginalName(), file.getMimeType().getMimeType());
    }

    public record DocumentDownload(Resource resource, String originalName, String mimeType) {}

    @PreAuthorize("hasRole('ADMIN')")
    @Transactional(propagation = Propagation.MANDATORY)
    public DocumentDownload downloadSubmittedDocument(Long profileId, Long fileId) {
        ExpertFile file = expertFileRepository.findSubmittedDocument(
                        profileId, fileId, FileTypeEnum.CERTIFICATE, FileTypeEnum.BUSINESS_REGISTRATION)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
        try {
            byte[] contents = expertFileStorage.readReviewDocument(file.getFilePath(), file.getStoredName(), MAX_FILE_SIZE);
            String originalName = file.getOriginalName().replaceAll("[\\p{Cntrl}/\\\\]", "_");
            return new DocumentDownload(new ByteArrayResource(contents),
                    originalName, file.getMimeType().getMimeType());
        } catch (NoSuchFileException | InvalidPathException e) {
            throw new CustomException(ErrorCode.NOT_FOUND);
        } catch (IOException e) {
            throw new CustomException(ErrorCode.FILE_STORAGE_FAILED);
        }
    }

    public DocumentDownload downloadServiceDeliverableFile(Long fileId) {
        ExpertFile file = getExpertFile(fileId);
        if (file.getFileType() != FileTypeEnum.SERVICE_DELIVERABLE) {
            throw new CustomException(ErrorCode.NOT_FOUND);
        }
        return new DocumentDownload(readableResource(file), file.getOriginalName(), file.getMimeType().getMimeType());
    }

    private Resource readableResource(ExpertFile expertFile) {
        try {
            Path filePath = Paths.get(expertFile.getFilePath()).toAbsolutePath().normalize();
            Resource resource = new UrlResource(filePath.toUri());

            if (!resource.exists() || !resource.isReadable()) {
                throw new CustomException(ErrorCode.NOT_FOUND);
            }

            return resource;

        } catch (MalformedURLException e) {
            throw new CustomException(ErrorCode.INTERNAL_SERVER_ERROR);
        }
    }

    @Transactional
    public void deleteReplacedFileIfUnused(ExpertFile replacedFile) {
        // Replaced uploads are best-effort cleanup only while they are untouched drafts.
        // Preserve OCR/NTS evidence and all files that may belong to a submitted review version.
        ExpertProfile owner = replacedFile.getExpertProfile();
        if (isReferenced(replacedFile.getId()) || replacedFile.getOcrRevision() > 0
                || (owner != null && (owner.getReviewVersion() > 0 || owner.getAppliedAt() != null))) {
            return;
        }

        expertFileRepository.delete(replacedFile);
        deletePhysicalFileAfterCommit(replacedFile);
    }

    private void validateUploadRequest(MultipartFile file, String purpose) {
        if (file == null || file.isEmpty()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }

        String originalFilename = file.getOriginalFilename();

        if (originalFilename == null || originalFilename.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }

        if (originalFilename.contains("..")
                || originalFilename.contains("/")
                || originalFilename.contains("\\")) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }

        parseFileType(purpose);
    }
    private void validateFileSignature(MultipartFile file, MimeTypeEnum mimeType) {
        try (var input = file.getInputStream()) {
            byte[] header = input.readNBytes(8);

            boolean valid = switch (mimeType) {
                case PDF -> header.length >= 4
                        && header[0] == 0x25
                        && header[1] == 0x50
                        && header[2] == 0x44
                        && header[3] == 0x46;

                case JPG -> header.length >= 3
                        && (header[0] & 0xFF) == 0xFF
                        && (header[1] & 0xFF) == 0xD8
                        && (header[2] & 0xFF) == 0xFF;

                case PNG -> header.length >= 8
                        && (header[0] & 0xFF) == 0x89
                        && header[1] == 0x50
                        && header[2] == 0x4E
                        && header[3] == 0x47
                        && header[4] == 0x0D
                        && header[5] == 0x0A
                        && header[6] == 0x1A
                        && header[7] == 0x0A;
            };

            if (!valid) {
                throw new CustomException(ErrorCode.INVALID_INPUT);
            }

        } catch (IOException e) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
    }

    private FileTypeEnum parseFileType(String purpose) {
        try {
            return FileTypeEnum.from(purpose);
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
    }

    private MimeTypeEnum parseMimeType(MultipartFile file) {
        try {
            return MimeTypeEnum.from(file.getContentType(), file.getOriginalFilename());
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.INVALID_INPUT);
        }
    }

    private ExpertProfile getMyExpertProfile(Long loginUserId) {
        return expertProfileRepository.findByUserId(loginUserId)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
    }

    private ExpertFile getExpertFile(Long fileId) {
        return expertFileRepository.findById(fileId)
                .orElseThrow(() -> new CustomException(ErrorCode.NOT_FOUND));
    }

    private ExpertFile getOwnedFile(Long fileId, ExpertProfile expertProfile) {
        ExpertFile expertFile = getExpertFile(fileId);

        if (!expertFile.getExpertProfile().getId().equals(expertProfile.getId())) {
            throw new CustomException(ErrorCode.FORBIDDEN);
        }

        return expertFile;
    }

    private boolean isReferenced(Long fileId) {
        return expertCertificateRepository.existsByFile_Id(fileId)
                || businessRegistrationInfoRepository.existsByFile_Id(fileId)
                || businessVerificationRepository.existsByFileId(fileId);
    }

    private void deletePhysicalFileAfterCommit(ExpertFile expertFile) {
        Runnable deletePhysicalFile = () -> {
            try {
                Files.deleteIfExists(Path.of(expertFile.getFilePath()));
            } catch (IOException | RuntimeException e) {
                log.warn("Failed to delete replaced file from disk. fileId={}, path={}",
                        expertFile.getId(), expertFile.getFilePath(), e);
            }
        };

        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deletePhysicalFile.run();
                }
            });
            return;
        }

        deletePhysicalFile.run();
    }
}
