package com.yunect.msgflow.identity.api;

/** 账号管理角色仅作用于当前签发方和租户。 */
public interface AccountAdministratorManagement {
    void set(AccountManagement.Actor actor, String targetSubjectId, boolean enabled);
}
