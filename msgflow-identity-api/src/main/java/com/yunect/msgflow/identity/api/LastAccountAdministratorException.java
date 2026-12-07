package com.yunect.msgflow.identity.api;

/** 至少保留一位启用的账号管理员。 */
public final class LastAccountAdministratorException extends RuntimeException {
    public LastAccountAdministratorException() { super("At least one account administrator is required"); }
}
