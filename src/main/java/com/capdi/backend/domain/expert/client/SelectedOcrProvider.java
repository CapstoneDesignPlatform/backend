package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

import java.util.Locale;

/** Selects exactly one configured OCR provider. Vision is explicitly opt-in and never used as a fallback. */
@Component
@Primary
public class SelectedOcrProvider implements OcrProvider {
    public enum Provider { LOCAL, VISION }

    private final OcrProvider local;
    private final OcrProvider vision;
    private final Provider selected;
    private final boolean visionEnabled;

    public SelectedOcrProvider(@Qualifier("localOcrProvider") OcrProvider local,
            @Qualifier("googleVisionOcrClient") OcrProvider vision,
            @Value("${OCR_PROVIDER:LOCAL}") String provider,
            @Value("${CAPDI_VISION_OCR_ENABLED:false}") boolean visionEnabled) {
        this.local = local;
        this.vision = vision;
        try { this.selected = Provider.valueOf(provider == null ? "LOCAL" : provider.strip().toUpperCase(Locale.ROOT)); }
        catch (IllegalArgumentException invalid) { throw new IllegalArgumentException("OCR_PROVIDER must be LOCAL or VISION"); }
        this.visionEnabled = visionEnabled;
    }

    @Override
    public String requestOcr(String filePath, MimeTypeEnum mimeType) {
        if (selected == Provider.VISION) {
            if (!visionEnabled) throw new CustomException(ErrorCode.OCR_FAILED);
            return vision.requestOcr(filePath, mimeType);
        }
        return local.requestOcr(filePath, mimeType);
    }

    public Provider selectedProvider() { return selected; }
}
