package com.yunect.msgflow.identity.api;

/** 账号不存在或版本已变化，不提供其他租户的信息。 */
public final class AccountConflictException extends RuntimeException {
    public AccountConflictException() { super("Account changed or unavailable"); }
}
