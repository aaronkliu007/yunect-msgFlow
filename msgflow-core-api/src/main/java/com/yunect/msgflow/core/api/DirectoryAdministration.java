package com.yunect.msgflow.core.api;

/** 必须基于当前已验证身份和产品目录管理授权判断。 */
@FunctionalInterface
public interface DirectoryAdministration {
    boolean canManage(ChatIdentity actor);
}
