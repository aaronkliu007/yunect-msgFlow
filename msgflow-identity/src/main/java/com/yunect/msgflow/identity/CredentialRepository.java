package com.yunect.msgflow.identity;

import java.util.Optional;

/** 身份模块内部存储端口，不允许其他模块直接访问其数据表。 */
public interface CredentialRepository {
    Optional<Credential> find(String tenantId, String loginName);

    record Credential(String tenantId, String loginName, String subjectId, String passwordHash, boolean enabled, long version) {
        public Credential(String tenantId, String loginName, String subjectId, String passwordHash, boolean enabled) {
            this(tenantId, loginName, subjectId, passwordHash, enabled, 0);
        }
        @Override public String toString() { return "Credential[redacted]"; }
    }
}
