package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.entity.MimeTypeEnum;

/** Selectable OCR engine contract used by the existing OCR persistence workflow. */
public interface OcrProvider {
    String requestOcr(String filePath, MimeTypeEnum mimeType);
}
