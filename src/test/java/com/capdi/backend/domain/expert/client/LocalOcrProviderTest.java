package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.global.exception.CustomException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LocalOcrProviderTest {
    @TempDir Path temp;

    @Test
    void rendersSyntheticKoreanDocumentPdfAndKeepsOutputContract() throws Exception {
        Path pdf = pdf(1);
        AtomicInteger pages = new AtomicInteger();
        var provider = new LocalOcrProvider("tesseract", "test-tessdata", (image, output, executable, tessdata, timeout) -> {
            assertEquals("tesseract", executable);
            assertEquals("test-tessdata", tessdata);
            assertTrue(timeout.compareTo(Duration.ZERO) > 0);
            assertTrue(Files.isRegularFile(image));
            BufferedImage raster;
            try { raster = ImageIO.read(image.toFile()); }
            catch (java.io.IOException e) { throw new AssertionError(e); }
            assertNotNull(raster);
            assertTrue((long) raster.getWidth() * raster.getHeight() <= 16_000_000L);
            pages.incrementAndGet();
            return "사업자등록번호: 123-45-67890\n상호: 합성테스트상사";
        });
        try {
            assertTrue(provider.requestOcr(pdf.toString(), MimeTypeEnum.PDF).contains("합성테스트상사"));
            assertEquals(1, pages.get());
        } finally { provider.stopWorker(); }
    }

    @Test
    void rejectsOversizedPageCountAndCorruptPdfWithoutCallingEngine() throws Exception {
        Path many = pdf(11);
        Path corrupt = temp.resolve("corrupt.pdf");
        Files.writeString(corrupt, "not a pdf");
        AtomicInteger calls = new AtomicInteger();
        var provider = new LocalOcrProvider("tesseract", "", (image, output, executable, tessdata, timeout) -> {
            calls.incrementAndGet(); return "unreachable";
        });
        try {
            assertThrows(CustomException.class, () -> provider.requestOcr(many.toString(), MimeTypeEnum.PDF));
            assertThrows(CustomException.class, () -> provider.requestOcr(corrupt.toString(), MimeTypeEnum.PDF));
            assertEquals(0, calls.get());
        } finally { provider.stopWorker(); }
    }

    @Test
    void rejectsOversizedImageDimensionsBeforeDecodingOrEngineCall() throws Exception {
        Path image = temp.resolve("wide.png");
        BufferedImage pixels = new BufferedImage(6_001, 1, BufferedImage.TYPE_INT_RGB);
        try { ImageIO.write(pixels, "png", image.toFile()); }
        finally { pixels.flush(); }
        AtomicInteger calls = new AtomicInteger();
        var provider = new LocalOcrProvider("tesseract", "", (path, output, executable, tessdata, timeout) -> {
            calls.incrementAndGet(); return "never";
        });
        try {
            assertThrows(CustomException.class, () -> provider.requestOcr(image.toString(), MimeTypeEnum.PNG));
            assertEquals(0, calls.get());
        } finally { provider.stopWorker(); }
    }

    @Test
    void rejectsConcurrentOcrAndDoesNotLeakOutputWhenBusy() throws Exception {
        Path pdf = pdf(1);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        var provider = new LocalOcrProvider("tesseract", "", (image, output, executable, tessdata, timeout) -> {
            entered.countDown();
            try { release.await(2, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            return "합성 결과";
        });
        var thread = new Thread(() -> provider.requestOcr(pdf.toString(), MimeTypeEnum.PDF));
        thread.start();
        try {
            assertTrue(entered.await(2, TimeUnit.SECONDS));
            assertThrows(CustomException.class, () -> provider.requestOcr(pdf.toString(), MimeTypeEnum.PDF));
        } finally {
            release.countDown(); thread.join(3_000); provider.stopWorker();
        }
        assertFalse(thread.isAlive());
    }

    private Path pdf(int pages) throws Exception {
        Path file = temp.resolve("synthetic-" + pages + ".pdf");
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                Path koreanFont = Path.of(System.getenv().getOrDefault("WINDIR", "C:/Windows"), "Fonts", "malgun.ttf");
                if (i == 0 && Files.isRegularFile(koreanFont)) {
                    var font = PDType0Font.load(document, koreanFont.toFile());
                    try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                        content.beginText(); content.setFont(font, 14); content.newLineAtOffset(48, 780);
                        content.showText("사업자등록증"); content.newLineAtOffset(0, -24);
                        content.showText("사업자등록번호: 123-45-67890"); content.newLineAtOffset(0, -24);
                        content.showText("상호: 합성테스트상사"); content.endText();
                    }
                }
            }
            document.save(file.toFile());
        }
        return file;
    }
}
