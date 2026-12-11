package com.yunect.msgflow.core.api;

import java.util.List;
import java.util.Optional;

/** 临时群属于消息核心，成员可见性由当前产品目录决定。 */
public interface GroupConversations {
    Optional<String> create(ChatIdentity actor,String operationId,String name,List<String> members);
    Optional<Group> describe(ChatIdentity actor,String conversationId);
    Optional<List<Member>> members(ChatIdentity actor,String conversationId);
    boolean addMember(ChatIdentity actor,String conversationId,String subjectId);
    boolean removeMember(ChatIdentity actor,String conversationId,String subjectId);
    boolean leave(ChatIdentity actor,String conversationId);
    boolean transferOwner(ChatIdentity actor,String conversationId,String subjectId);
    record Group(String conversationId,String name) { }
    record Member(String subjectId,String displayName,boolean owner) { }
    final class Conflict extends RuntimeException { public Conflict(){super("Group creation conflicts with an existing operation");} }
}
