package com.capdi.backend.domain.expert.client;

import com.capdi.backend.domain.expert.entity.MimeTypeEnum;
import com.capdi.backend.global.exception.CustomException;
import com.capdi.backend.global.exception.ErrorCode;
import jakarta.annotation.PreDestroy;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

/** Runs the installed Tesseract CLI on locally rendered, size-limited images; OCR output is never logged. */
@Component
public class LocalOcrProvider implements OcrProvider {
    private static final long MAX_FILE_BYTES = 10L * 1024 * 1024;
    private static final int MAX_PAGES = 10;
    private static final int DPI = 200;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final int MAX_TEXT_CHARS = 100_000;
    private static final Duration TOTAL_TIMEOUT = Duration.ofSeconds(90);
    private static final Duration PROCESS_TIMEOUT = Duration.ofSeconds(20);

    private final String executable;
    private final String tessdataPrefix;
    private final OcrRunner runner;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
            new SynchronousQueue<>(), task -> {
                Thread thread = new Thread(task, "capdi-local-ocr");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    @Autowired
    public LocalOcrProvider(@Value("${capdi.ocr.local.executable:tesseract}") String executable,
            @Value("${capdi.ocr.local.tessdata-prefix:}") String tessdataPrefix) {
        this(executable, tessdataPrefix, LocalOcrProvider::runTesseract);
    }

    LocalOcrProvider(String executable, String tessdataPrefix, OcrRunner runner) {
        this.executable = executable == null || executable.isBlank() ? "tesseract" : executable.strip();
        this.tessdataPrefix = tessdataPrefix == null ? "" : tessdataPrefix.strip();
        this.runner = runner;
    }

    @Override
    public String requestOcr(String filePath, MimeTypeEnum mimeType) {
        if (filePath == null || mimeType == null || !busy.compareAndSet(false, true)) {
            throw new CustomException(ErrorCode.OCR_FAILED);
        }
        Future<String> task;
        try {
            task = worker.submit(() -> {
                try { return recognize(Path.of(filePath), mimeType); }
                finally { busy.set(false); }
            });
        } catch (RuntimeException rejected) {
            busy.set(false);
            throw new CustomException(ErrorCode.OCR_FAILED);
        }
        try {
            String text = task.get(TOTAL_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
            if (text == null || text.isBlank()) return "";
            if (text.length() > MAX_TEXT_CHARS) throw new CustomException(ErrorCode.OCR_FAILED);
            return text;
        } catch (TimeoutException timeout) {
            task.cancel(true);
            throw new CustomException(ErrorCode.OCR_TIMEOUT);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            task.cancel(true);
            throw new CustomException(ErrorCode.OCR_TIMEOUT);
        } catch (ExecutionException failed) {
            Throwable cause = failed.getCause();
            if (cause instanceof CustomException custom) throw custom;
            throw new CustomException(ErrorCode.OCR_FAILED);
        }
    }

    private String recognize(Path source, MimeTypeEnum mimeType) {
        Path work = null;
        try {
            if (!Files.isRegularFile(source) || Files.size(source) <= 0 || Files.size(source) > MAX_FILE_BYTES) fail();
            work = Files.createTempDirectory("capdi-local-ocr-");
            if (mimeType == MimeTypeEnum.PDF) return recognizePdf(source, work);
            if (mimeType != MimeTypeEnum.JPG && mimeType != MimeTypeEnum.PNG) fail();
            BufferedImage image = readBoundedImage(source);
            String text;
            try { text = runner.recognize(source, work.resolve("image-output"), executable, tessdataPrefix, PROCESS_TIMEOUT); }
            finally { image.flush(); }
            return bounded(text);
        } catch (CustomException known) {
            throw known;
        } catch (Exception ignored) {
            throw new CustomException(ErrorCode.OCR_FAILED);
        } finally {
            if (work != null) deleteTree(work);
        }
    }

    private BufferedImage readBoundedImage(Path source) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(source.toFile())) {
            if (input == null) fail();
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) fail();
            ImageReader reader = readers.next();
            try {
                reader.setInput(input, true, true);
                checkDimensions(reader.getWidth(0), reader.getHeight(0));
                BufferedImage image = reader.read(0);
                if (image == null) fail();
                return image;
            } finally { reader.dispose(); }
        }
    }

    private String recognizePdf(Path source, Path work) throws IOException {
        try (var document = Loader.loadPDF(source.toFile())) {
            if (document.isEncrypted() || document.getNumberOfPages() < 1 || document.getNumberOfPages() > MAX_PAGES) fail();
            PDFRenderer renderer = new PDFRenderer(document);
            StringBuilder combined = new StringBuilder();
            for (int page = 0; page < document.getNumberOfPages(); page++) {
                var box = document.getPage(page).getMediaBox();
                long width = (long) Math.ceil(box.getWidth() * DPI / 72.0);
                long height = (long) Math.ceil(box.getHeight() * DPI / 72.0);
                checkDimensions(width, height);
                BufferedImage bitmap = renderer.renderImageWithDPI(page, DPI, ImageType.RGB);
                try {
                    checkDimensions(bitmap.getWidth(), bitmap.getHeight());
                    Path image = work.resolve("page-" + page + ".png");
                    if (!ImageIO.write(bitmap, "png", image.toFile())) fail();
                    String text = runner.recognize(image, work.resolve("page-" + page + "-output"),
                            executable, tessdataPrefix, PROCESS_TIMEOUT);
                    if (text != null && !text.isBlank()) {
                        if (!combined.isEmpty()) combined.append('\n');
                        combined.append(text.strip());
                        if (combined.length() > MAX_TEXT_CHARS) fail();
                    }
                } finally {
                    bitmap.flush();
                }
            }
            return combined.toString();
        }
    }

    private void checkDimensions(long width, long height) {
        if (width <= 0 || height <= 0 || width > 6_000 || height > 6_000 || width * height > MAX_PIXELS) fail();
    }

    private String bounded(String text) {
        if (text == null) return "";
        if (text.length() > MAX_TEXT_CHARS) fail();
        return text;
    }

    private void fail() { throw new CustomException(ErrorCode.OCR_FAILED); }

    private static String runTesseract(Path image, Path outputBase, String executable, String tessdataPrefix, Duration timeout) {
        Path output = outputBase.resolveSibling(outputBase.getFileName() + ".txt");
        Process process = null;
        try {
            var command = new java.util.ArrayList<String>();
            command.add(executable);
            command.add(image.toString());
            command.add(outputBase.toString());
            command.add("-l"); command.add("kor+eng");
            command.add("--psm"); command.add("6");
            ProcessBuilder builder = new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD);
            if (!tessdataPrefix.isBlank()) builder.environment().put("TESSDATA_PREFIX", tessdataPrefix);
            process = builder.start();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                throw new CustomException(ErrorCode.OCR_TIMEOUT);
            }
            if (process.exitValue() != 0 || !Files.isRegularFile(output) || Files.size(output) > MAX_TEXT_CHARS * 4L) {
                throw new CustomException(ErrorCode.OCR_FAILED);
            }
            return Files.readString(output, java.nio.charset.StandardCharsets.UTF_8);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            if (process != null) process.destroyForcibly();
            throw new CustomException(ErrorCode.OCR_TIMEOUT);
        } catch (IOException ignored) {
            if (process != null) process.destroyForcibly();
            throw new CustomException(ErrorCode.OCR_FAILED);
        } finally {
            try { Files.deleteIfExists(output); } catch (IOException ignored) { }
        }
    }

    private static void deleteTree(Path root) {
        try (var paths = Files.walk(root)) {
            paths.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try { Files.deleteIfExists(path); } catch (IOException ignored) { }
            });
        } catch (IOException ignored) { }
    }

    @PreDestroy
    void stopWorker() { worker.shutdownNow(); }

    @FunctionalInterface interface OcrRunner {
        String recognize(Path image, Path outputBase, String executable, String tessdataPrefix, Duration timeout);
    }
}
