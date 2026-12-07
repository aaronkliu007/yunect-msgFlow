package com.yunect.msgflow.core.api;

import java.net.URI;

/** An identity tuple; the application must derive it from an authenticated Identity token. */
public record ChatIdentity(String issuer, String tenantId, String subjectId) {
    public ChatIdentity {
        validate(issuer, 255); validate(tenantId, 128); validate(subjectId, 255);
        URI value = URI.create(issuer);
        if (value.getHost() == null || value.getRawUserInfo() != null || value.getRawQuery() != null || value.getRawFragment() != null
                || !("https".equalsIgnoreCase(value.getScheme()) || "http".equalsIgnoreCase(value.getScheme()))) {
            throw new IllegalArgumentException("Invalid issuer");
        }
    }
    private static void validate(String value, int maximum) {
        if (value == null || value.isBlank() || value.length() > maximum || value.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid identity");
        }
    }
}
