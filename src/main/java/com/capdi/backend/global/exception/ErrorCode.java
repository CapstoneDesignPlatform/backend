package com.capdi.backend.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    PAYMENT_EXECUTION_STORAGE_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "결제 결과 저장을 확인할 수 없습니다. 조회 및 대사가 필요합니다."),
    PAYMENT_GATEWAY_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "결제 공급자 실행을 사용할 수 없습니다."),
    PAYMENT_EXECUTION_CONFLICT(HttpStatus.CONFLICT, "현재 결제 시도를 실행할 수 없습니다."),
    PAYMENT_EXECUTION_STALE(HttpStatus.CONFLICT, "오래된 결제 실행 결과입니다."),
    PAYMENT_EVENT_INVALID(HttpStatus.BAD_REQUEST, "검증할 수 없는 결제 이벤트입니다."),
    PAYMENT_EVENT_CONFLICT(HttpStatus.CONFLICT, "결제 이벤트 식별 정보가 충돌합니다."),
    PAYMENT_FINANCIAL_POLICY_UNCONFIRMED(HttpStatus.SERVICE_UNAVAILABLE, "Contract and tax policies require review."),
    PAYMENT_IDEMPOTENCY_CONFLICT(HttpStatus.CONFLICT, "동일 멱등키의 요청 내용이 다릅니다."),
    PAYMENT_NOT_ELIGIBLE(HttpStatus.CONFLICT, "결제 주문을 생성할 수 없는 선정 상태입니다."),
    PAYMENT_INVALID_AMOUNT(HttpStatus.CONFLICT, "확정 금액은 양수인 원화 정수 금액이어야 합니다."),
    PAYMENT_ORDER_CONFLICT(HttpStatus.CONFLICT, "기존 결제 주문과 요청 또는 거래 정보가 다릅니다."),
    PAYMENT_ORDER_BUSY(HttpStatus.CONFLICT, "결제 주문 처리 중입니다. 기존 주문을 확인해주세요."),
    NTS_CONFIRMATION_REQUIRED(HttpStatus.CONFLICT, "현재 자료의 사용자 확인이 필요합니다."),
    NTS_ALREADY_RUNNING(HttpStatus.CONFLICT, "동일한 자료의 검증이 진행 중입니다."),
    NTS_RESULT_STORAGE_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "검증 결과 저장을 확인할 수 없습니다. 결과를 다시 조회해주세요."),
    NTS_FILE_UNAVAILABLE(HttpStatus.CONFLICT, "검증 대상 파일을 확인할 수 없습니다."),
    OCR_ALREADY_RUNNING(HttpStatus.CONFLICT, "OCR 처리가 진행 중입니다."),
    OCR_RESULT_STALE(HttpStatus.CONFLICT, "최신 OCR 실행과 일치하지 않는 결과입니다."),
    OCR_EMPTY(HttpStatus.UNPROCESSABLE_ENTITY, "문서에서 텍스트를 찾지 못했습니다."),
    OCR_FAILED(HttpStatus.BAD_GATEWAY, "OCR 처리에 실패했습니다."),
    OCR_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "OCR 처리 시간이 초과되었습니다."),
    FILE_STORAGE_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "파일 저장에 실패했습니다."),
    CLIENT_FILE_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "Uploaded file exceeds the 10 MB limit."),
    CLIENT_FILE_ALREADY_ATTACHED(HttpStatus.CONFLICT, "File is already attached to an announcement."),
    CLIENT_FILE_LIMIT_REACHED(HttpStatus.CONFLICT, "The maximum number of pending or attached files has been reached."),

    // 공통
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "입력값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "인증이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "접근 권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 리소스를 찾을 수 없습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류가 발생했습니다."),

    // 회원
    USER_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 사용자입니다."),
    EMAIL_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
    INVALID_PASSWORD(HttpStatus.UNAUTHORIZED, "비밀번호가 올바르지 않습니다."),
    INVALID_SIGNUP_ROLE(HttpStatus.BAD_REQUEST, "해당 역할로는 회원가입이 불가합니다."),
    EXPERT_BUSINESS_NAME_REQUIRED(HttpStatus.BAD_REQUEST, "전문가 회원가입 시 업체명은 필수입니다."),
    EXPERT_NOT_APPROVED(HttpStatus.FORBIDDEN, "승인되지 않은 전문가입니다."),
    KAKAO_LOGIN_FAILED(HttpStatus.UNAUTHORIZED, "카카오 로그인에 실패했습니다. 다시 시도해주세요."),
    KAKAO_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "카카오 로그인 서비스에 일시적으로 연결할 수 없습니다."),
    SOCIAL_ACCOUNT_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 가입된 카카오 계정입니다."),
    SOCIAL_LOGIN_ONLY(HttpStatus.UNAUTHORIZED, "카카오 로그인으로 가입한 계정입니다. 카카오로 로그인해주세요."),

    // 전문가
    EXPERT_PROFILE_NOT_FOUND(HttpStatus.NOT_FOUND, "전문가 프로필을 찾을 수 없습니다."),
    EXPERT_PROFILE_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 전문가 프로필이 존재합니다."),
    EXPERT_CERTIFICATE_NOT_FOUND(HttpStatus.NOT_FOUND, "전문가 자격증 정보를 찾을 수 없습니다."),
    BUSINESS_REGISTRATION_INFO_NOT_FOUND(HttpStatus.NOT_FOUND, "사업자 등록 정보를 찾을 수 없습니다."),
    ALREADY_VERIFICATION_PENDING(HttpStatus.CONFLICT, "이미 심사 대기 중인 인증 신청이 있습니다."),
    ALREADY_VERIFIED(HttpStatus.CONFLICT, "이미 승인된 전문가입니다."),
    INVALID_EXPERT_SPECIALTY(HttpStatus.BAD_REQUEST, "지원하지 않는 전문가 유형입니다."),
    VERIFICATION_REQUIREMENT_NOT_MET(HttpStatus.BAD_REQUEST, "인증 신청 조건을 확인해주세요."),
    INVALID_ADMIN_VERIFICATION_DECISION(HttpStatus.BAD_REQUEST, "승인 또는 반려를 선택해주세요."),
    EXPERT_VERIFICATION_REJECT_REASON_REQUIRED(HttpStatus.BAD_REQUEST, "반려 사유를 입력해주세요."),
    EXPERT_VERIFICATION_STALE(HttpStatus.CONFLICT, "신청본이 변경되었습니다. 최신 심사 정보를 다시 조회해주세요."),
    EXPERT_VERIFICATION_NOT_PENDING(HttpStatus.CONFLICT, "심사 대기 중인 전문가만 승인하거나 반려할 수 있습니다."),

    // 토큰
    INVALID_TOKEN(HttpStatus.UNAUTHORIZED, "유효하지 않은 토큰입니다."),
    EXPIRED_TOKEN(HttpStatus.UNAUTHORIZED, "만료된 토큰입니다."),
    PHONE_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "휴대폰 인증이 필요합니다."),
    ADMIN_MFA_CHALLENGE_INVALID(HttpStatus.UNAUTHORIZED, "관리자 OTP 인증이 필요하거나 challenge가 만료되었습니다."),
    REFRESH_TOKEN_NOT_FOUND(HttpStatus.UNAUTHORIZED, "리프레시 토큰을 찾을 수 없습니다."),
    REFRESH_TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "리프레시 토큰이 만료되었습니다."),

    // 공고
    ANNOUNCEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 공고입니다."),
    JOB_POST_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 잡포스트입니다."),
    ANNOUNCEMENT_CLOSED(HttpStatus.CONFLICT, "마감된 공고입니다."),
    ANNOUNCEMENT_FORBIDDEN(HttpStatus.FORBIDDEN, "공고에 대한 권한이 없습니다."),
    ANNOUNCEMENT_NOT_EDITABLE(HttpStatus.CONFLICT, "마감 전 공고의 기업정보만 수정할 수 있습니다."),
    SERVICE_NOT_IN_PROGRESS(HttpStatus.CONFLICT, "서비스 수행 단계에서만 처리할 수 있습니다."),
    SERVICE_DELIVERABLE_REQUIRED(HttpStatus.CONFLICT, "서비스 완료를 위해 결과물 파일을 하나 이상 등록해야 합니다."),
    SERVICE_REVISION_REQUIRED(HttpStatus.CONFLICT, "수정 요청된 파일을 다시 제출해야 수령 확인할 수 있습니다."),
    DELIVERABLE_NOT_EDITABLE(HttpStatus.CONFLICT, "현재 상태에서는 파일을 수정하거나 삭제할 수 없습니다."),
    ANNOUNCEMENT_NOT_CLOSEABLE(HttpStatus.CONFLICT, "마감 가능한 상태의 공고가 아닙니다."),
    NO_BIDS_TO_CLOSE(HttpStatus.CONFLICT, "입찰 신청이 없어 마감할 수 없습니다."),
    ANNOUNCEMENT_NOT_IN_SELECTION_STEP(HttpStatus.CONFLICT, "전문가 선택 가능한 상태의 공고가 아닙니다."),
    ANNOUNCEMENT_INVALID_STATUS_TRANSITION(HttpStatus.CONFLICT, "공고 상태를 변경할 수 없습니다. 취소된 공고는 재개할 수 없으며, 전문가 선정 이후에는 일반 취소가 불가능합니다."),
    CLIENT_INFO_INCOMPLETE(HttpStatus.CONFLICT,"의뢰인의 기업정보(상호명, 사업자등록번호)를 먼저 입력해주세요."),
    CLIENT_INFO_REQUIRED_AFTER_BID(HttpStatus.CONFLICT, "입찰이 접수된 공고의 상호명과 사업자등록번호는 비울 수 없습니다."),
    GUEST_CLIENT_INFO_SHARED(HttpStatus.CONFLICT, "여러 공고가 공유하는 비회원 기업정보는 수정할 수 없습니다."),
    CODE_GENERATION_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "의뢰 코드 생성에 실패했습니다. 다시 시도해주세요."),
    CURRENT_INDUSTRY_DETAIL_REQUIRED(HttpStatus.BAD_REQUEST, "건설업 관련/비 건설업 관련 선택 시 상세 내용은 필수입니다."),
    DIAGNOSIS_REASON_DETAIL_REQUIRED(HttpStatus.BAD_REQUEST, "진단 사유가 기타인 경우 상세 내용은 필수입니다."),

    // 입찰
    BID_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 입찰입니다."),
    BID_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 입찰에 참여했습니다."),
    BID_PRICE_TOO_LOW(HttpStatus.BAD_REQUEST, "입찰 가격이 최저가보다 낮습니다."),
    BID_ALREADY_PROCESSED(HttpStatus.CONFLICT, "이미 처리된 입찰입니다."),
    SELECTION_CHANGED(HttpStatus.CONFLICT, "선정 정보가 변경되었습니다. 현재 선정 정보를 다시 조회해 주세요."),
    SELECTION_NOT_CANCELABLE(HttpStatus.CONFLICT, "현재 진행 단계에서는 선정을 취소할 수 없습니다."),
    SELECTION_PAYMENT_STARTED(HttpStatus.CONFLICT, "결제 시도가 시작된 선정은 취소할 수 없습니다."),

    // 계약/결제
    CONTRACT_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 계약입니다."),
    PAYMENT_FAILED(HttpStatus.BAD_REQUEST, "결제에 실패했습니다."),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 결제입니다."),

    // 정산
    SETTLEMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 정산입니다."),
    SETTLEMENT_ALREADY_DONE(HttpStatus.CONFLICT, "이미 정산이 완료되었습니다."),

    // 평가
    REVIEW_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 평가를 작성했습니다."),
    REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "존재하지 않는 평가입니다."),

    // 기업 정보
    CLIENT_INFO_NOT_FOUND(HttpStatus.NOT_FOUND, "기업 정보를 찾을 수 없습니다."),
    CLIENT_INFO_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 기업 정보가 등록되어 있습니다."),

    // 알림톡
    ALIMTALK_SEND_FAILED(HttpStatus.SERVICE_UNAVAILABLE, "인증번호 발송에 실패했습니다. 잠시 후 다시 시도해주세요."),

    // 휴대폰 인증
    INVALID_PHONE_NUMBER(HttpStatus.BAD_REQUEST, "올바른 휴대폰 번호가 아닙니다."),
    PHONE_VERIFICATION_TOO_SOON(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 요청해주세요."),
    PHONE_VERIFICATION_DAILY_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "오늘 인증 요청 횟수를 초과했습니다."),
    PHONE_VERIFICATION_SERVICE_LIMIT(HttpStatus.SERVICE_UNAVAILABLE, "인증 요청이 많아 잠시 이용할 수 없습니다."),
    PHONE_VERIFICATION_FAILED(HttpStatus.BAD_REQUEST, "인증번호가 올바르지 않거나 만료되었습니다.");

    private final HttpStatus httpStatus;
    private final String message;
}
