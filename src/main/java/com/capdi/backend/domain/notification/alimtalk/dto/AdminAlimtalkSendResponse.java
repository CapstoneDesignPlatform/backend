package com.capdi.backend.domain.notification.alimtalk.dto;

import java.util.List;

/** Does not contain recipient phone number, message body, credentials or NHN response text. */
public record AdminAlimtalkSendResponse(String requestId, boolean accepted, Integer providerResultCode,
                                        List<NhnAlimtalkDtos.RecipientSubmission> recipients) { }
