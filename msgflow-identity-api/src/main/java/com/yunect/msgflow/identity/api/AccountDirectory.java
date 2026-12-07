package com.yunect.msgflow.identity.api;

import java.util.Optional;

/** 账号管理者可读取的最小账号资料，不包含密码或密码摘要。 */
public interface AccountDirectory {
    boolean canManage(AccountManagement.Actor actor);
    Optional<Account> findBySubject(AccountManagement.Actor actor,String subjectId);
    record Account(String loginName,String subjectId,boolean enabled,long version) { }
}
