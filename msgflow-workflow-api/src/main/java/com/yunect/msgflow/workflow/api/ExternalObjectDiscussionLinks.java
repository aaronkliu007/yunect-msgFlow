package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;
import java.util.UUID;

/** Caller authorizes the target in the owning product for each request. */
public interface ExternalObjectDiscussionLinks {
    record Target(String origin,String tenant,String project,String type,UUID id) { }
    boolean link(ChatIdentity actor,Target target,DiscussionLinks.Source source);
    Optional<DiscussionLinks.Source> source(ChatIdentity actor,Target target);
}
