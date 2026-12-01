package com.capdi.backend.domain.notification.alimtalk;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;

/** Configuration never exposes its credential fields through toString(). */
@ConfigurationProperties(prefix = "nhn.alimtalk")
public class NhnAlimtalkProperties {
    private boolean enabled;
    private String appKey = "";
    private String secretKey = "";
    private String secretKeyFile = "";
    private String senderKey = "";
    private String templateCode = "";
    private boolean templateApproved;
    private Duration connectTimeout = Duration.ofSeconds(3);
    private Duration readTimeout = Duration.ofSeconds(10);

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getAppKey() { return appKey; }
    public void setAppKey(String appKey) { this.appKey = appKey == null ? "" : appKey; }
    public String getSecretKey() { return secretKey; }
    public void setSecretKey(String secretKey) { this.secretKey = secretKey == null ? "" : secretKey; }
    public String getSecretKeyFile() { return secretKeyFile; }
    public void setSecretKeyFile(String secretKeyFile) { this.secretKeyFile = secretKeyFile == null ? "" : secretKeyFile; }
    public String getSenderKey() { return senderKey; }
    public void setSenderKey(String senderKey) { this.senderKey = senderKey == null ? "" : senderKey; }
    public String getTemplateCode() { return templateCode; }
    public void setTemplateCode(String templateCode) { this.templateCode = templateCode == null ? "" : templateCode; }
    public boolean isTemplateApproved() { return templateApproved; }
    public void setTemplateApproved(boolean templateApproved) { this.templateApproved = templateApproved; }
    public Duration getConnectTimeout() { return connectTimeout; }
    public void setConnectTimeout(Duration connectTimeout) { this.connectTimeout = connectTimeout; }
    public Duration getReadTimeout() { return readTimeout; }
    public void setReadTimeout(Duration readTimeout) { this.readTimeout = readTimeout; }

    public String requireAppKey() {
        if (appKey.isBlank() || appKey.length() > 200 || !appKey.matches("[A-Za-z0-9_-]+")) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
        return appKey;
    }

    public String requireSecretKey() {
        if (!secretKeyFile.isBlank()) {
            if (!secretKey.isBlank()) throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
            try {
                Path path = Path.of(secretKeyFile);
                if (!path.isAbsolute() || Files.isSymbolicLink(path)
                        || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IllegalArgumentException();
                }
                byte[] bytes;
                try (InputStream in = Files.newInputStream(path)) { bytes = in.readNBytes(4097); }
                try {
                    if (bytes.length == 0 || bytes.length > 4096) throw new IllegalArgumentException();
                    String value = new String(bytes, StandardCharsets.US_ASCII);
                    if (value.endsWith("\r\n")) value = value.substring(0, value.length() - 2);
                    else if (value.endsWith("\n")) value = value.substring(0, value.length() - 1);
                    if (value.isBlank() || value.length() > 4096 || value.chars().anyMatch(c -> c < 33 || c > 126)) {
                        throw new IllegalArgumentException();
                    }
                    return value;
                } finally { Arrays.fill(bytes, (byte) 0); }
            } catch (Exception ignored) {
                throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
            }
        }
        if (secretKey.isBlank() || secretKey.length() > 4096
                || secretKey.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
        return secretKey;
    }

    public void requireSendConfiguration() {
        if (!enabled) throw new NhnAlimtalkException(NhnAlimtalkException.Failure.DISABLED);
        requireAppKey();
        requireSecretKey();
        if (senderKey.isBlank() || senderKey.length() > 40 || templateCode.isBlank()
                || templateCode.length() > 20 || !templateApproved
                || invalidTimeout(connectTimeout) || invalidTimeout(readTimeout)) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
    }

    public void requireQueryConfiguration() {
        requireAppKey();
        requireSecretKey();
        if (invalidTimeout(connectTimeout) || invalidTimeout(readTimeout)) {
            throw new NhnAlimtalkException(NhnAlimtalkException.Failure.CONFIGURATION);
        }
    }

    private static boolean invalidTimeout(Duration d) {
        return d == null || d.isZero() || d.isNegative() || d.compareTo(Duration.ofSeconds(60)) > 0;
    }

    @Override public String toString() { return "NhnAlimtalkProperties[REDACTED]"; }
}
