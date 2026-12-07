package com.yunect.msgflow.identity.api;

/** 产品内部公开授权端口，不授予跨租户管理权限。 */
@FunctionalInterface
public interface AccountManagementAuthorization {
    boolean canManage(AccountManagement.Actor actor);
}
