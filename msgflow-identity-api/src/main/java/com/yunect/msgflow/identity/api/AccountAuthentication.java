package com.yunect.msgflow.identity.api;

import java.util.Optional;

/** 登录账号由 msgFlow 管理；调用方负责保护并清理所提供的密码。 */
public interface AccountAuthentication {
    Optional<AuthenticatedAccount> authenticate(String tenantId, String loginName, char[] password);
    record AuthenticatedAccount(String tenantId, String subjectId, long credentialVersion) { }
}
