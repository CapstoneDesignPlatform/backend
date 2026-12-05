package com.capdi.backend.domain.notification.alimtalk;

/** Fixed-code failures only; provider bodies, credentials and recipient data are never retained. */
public final class NhnAlimtalkException extends RuntimeException {
    public enum Failure { DISABLED, CONFIGURATION, NETWORK, NETWORK_UNKNOWN, TIMEOUT_UNKNOWN, PROVIDER_HTTP, PROVIDER_REJECTED, INVALID_RESPONSE }
    private final Failure failure;
    private final Integer httpStatus;
    private final Integer providerCode;

    public NhnAlimtalkException(Failure failure) { this(failure, null, null); }
    public NhnAlimtalkException(Failure failure, Integer httpStatus, Integer providerCode) {
        super("NHN AlimTalk operation failed: " + failure.name());
        this.failure = failure;
        this.httpStatus = httpStatus;
        this.providerCode = providerCode;
    }
    public Failure failure() { return failure; }
    public Integer httpStatus() { return httpStatus; }
    public Integer providerCode() { return providerCode; }
}
