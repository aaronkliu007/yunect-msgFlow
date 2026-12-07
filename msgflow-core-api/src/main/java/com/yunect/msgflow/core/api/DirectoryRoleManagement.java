package com.yunect.msgflow.core.api;

/** 产品内目录管理角色由已授权的当前员工维护。 */
public interface DirectoryRoleManagement {
    void set(ChatIdentity administrator,String targetSubjectId,boolean enabled);
    RoleStatus status(ChatIdentity administrator,String targetSubjectId);
    record RoleStatus(boolean assigned,boolean bootstrap) { }
}
