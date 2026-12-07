package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalWorkItemAuthorization;
import java.net.URI;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;

/** 两个产品分别判定当前用户权限；仅保存消息编号，不保存正文。 */
public final class ExternalDiscussionLinkService implements ExternalDiscussionLinks {
    private final JdbcExternalDiscussionLinkStore store;private final MessageSelectionAccess messages;private final ExternalWorkItemAuthorization workItems;
    public ExternalDiscussionLinkService(JdbcExternalDiscussionLinkStore store,MessageSelectionAccess messages,ExternalWorkItemAuthorization workItems){this.store=Objects.requireNonNull(store);this.messages=Objects.requireNonNull(messages);this.workItems=Objects.requireNonNull(workItems);}
    @Override public boolean link(ChatIdentity actor,WorkItem item,Source source) {
        validate(actor,item);validate(source);
        if(!workItems.canRead(actor,item)||!workItems.canLink(actor,item)||!visible(actor,source))return false;
        store.put(actor,item,source);return true;
    }
    @Override public Optional<Source> source(ChatIdentity actor,WorkItem item) {
        validate(actor,item);if(!workItems.canRead(actor,item))return Optional.empty();return store.find(actor,item).filter(source->visible(actor,source));
    }
    private boolean visible(ChatIdentity actor,Source source) {
        var result=Objects.requireNonNull(messages.readVisiblePreviews(actor,source.conversationId(),source.messageIds()));
        return result.isPresent()&&result.get().size()==source.messageIds().size()&&result.get().stream().allMatch(Objects::nonNull);
    }
    private static void validate(ChatIdentity actor,WorkItem item) {
        Objects.requireNonNull(actor);if(item==null||item.workItemId()==null)throw new IllegalArgumentException("Invalid work item");
        text(item.tenantId(),128);text(item.projectId(),128);text(item.productOrigin(),255);
        URI origin=URI.create(item.productOrigin());
        if(!"https".equalsIgnoreCase(origin.getScheme())||origin.getHost()==null||origin.getRawUserInfo()!=null||origin.getRawQuery()!=null||origin.getRawFragment()!=null||!(origin.getRawPath()==null||origin.getRawPath().isEmpty())||origin.getPort()==0||origin.getPort()>65535)throw new IllegalArgumentException("Invalid product origin");
    }
    private static void validate(Source source) {
        if(source==null)throw new IllegalArgumentException("Invalid source");text(source.conversationId(),128);
        if(source.messageIds().isEmpty()||source.messageIds().size()>20||new HashSet<>(source.messageIds()).size()!=source.messageIds().size())throw new IllegalArgumentException("Invalid selection");source.messageIds().forEach(id->text(id,128));
    }
    private static void text(String value,int max){if(value==null||value.isBlank()||value.length()>max||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid identifier");}
}
