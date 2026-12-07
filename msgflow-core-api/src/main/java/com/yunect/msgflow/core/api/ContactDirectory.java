package com.yunect.msgflow.core.api;

import java.util.List;

/** 按当前员工权限搜索可联系人员，不应返回无权访问的身份资料。 */
@FunctionalInterface
public interface ContactDirectory {
    Page search(ChatIdentity actor,String keyword,String after);
    record Contact(String subjectId,String displayName,String organization) { }
    record Page(List<Contact> items,String nextCursor) { }
}
