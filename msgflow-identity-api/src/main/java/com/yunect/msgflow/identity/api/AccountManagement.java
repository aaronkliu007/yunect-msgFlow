package com.yunect.msgflow.identity.api;

import java.net.URI;

/** 操作人只能由已验证的产品会话创建，密码由调用者负责清理。 */
public interface AccountManagement {
    void create(Actor actor, String loginName, String subjectId, char[] password);
    void changePassword(Actor actor, String loginName, long expectedVersion, char[] password);
    void setEnabled(Actor actor, String loginName, long expectedVersion, boolean enabled);

    record Actor(String issuer, String tenantId, String subjectId) {
        public Actor {
            valid(issuer, 255); valid(tenantId, 128); valid(subjectId, 255);
            URI uri = URI.create(issuer);
            if (uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))) throw new IllegalArgumentException("Invalid issuer");
        }
        private static void valid(String value, int max) {
            if (value == null || value.isBlank() || value.length() > max || value.chars().anyMatch(Character::isISOControl)) throw new IllegalArgumentException("Invalid actor");
        }
    }
}
