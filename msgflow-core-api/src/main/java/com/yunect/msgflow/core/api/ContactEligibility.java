package com.yunect.msgflow.core.api;

/** 必须按当前操作者校验目标员工的目录可见性及 msgFlow 使用资格；服务异常不得返回成功。 */
@FunctionalInterface
public interface ContactEligibility {
    boolean canContact(ChatIdentity actor, String targetSubjectId);
}
