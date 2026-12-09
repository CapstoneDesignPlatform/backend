package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.global.exception.CustomException;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class SelectedOcrProviderTest {
    @Test
    void defaultsToLocalProvider() {
        AtomicInteger localCalls = new AtomicInteger();
        AtomicInteger visionCalls = new AtomicInteger();
        OcrProvider local = (path, mime) -> { localCalls.incrementAndGet(); return "local"; };
        OcrProvider vision = (path, mime) -> { visionCalls.incrementAndGet(); return "vision"; };
        var selected = new SelectedOcrProvider(local, vision, "LOCAL", false);

        assertEquals("local", selected.requestOcr("synthetic.pdf", MimeTypeEnum.PDF));
        assertEquals(1, localCalls.get());
        assertEquals(0, visionCalls.get());
    }

    @Test
    void visionRequiresExplicitFlagAndNeverFallsBack() {
        AtomicInteger localCalls = new AtomicInteger();
        AtomicInteger visionCalls = new AtomicInteger();
        OcrProvider local = (path, mime) -> { localCalls.incrementAndGet(); return "local"; };
        OcrProvider vision = (path, mime) -> { visionCalls.incrementAndGet(); throw new CustomException(com.capdi.backend.global.exception.ErrorCode.OCR_FAILED); };
        var blocked = new SelectedOcrProvider(local, vision, "VISION", false);
        assertThrows(CustomException.class, () -> blocked.requestOcr("synthetic.pdf", MimeTypeEnum.PDF));
        assertEquals(0, visionCalls.get());
        assertEquals(0, localCalls.get());

        var enabled = new SelectedOcrProvider(local, vision, "VISION", true);
        assertThrows(CustomException.class, () -> enabled.requestOcr("synthetic.pdf", MimeTypeEnum.PDF));
        assertEquals(1, visionCalls.get());
        assertEquals(0, localCalls.get());
    }
}
