package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.*;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Objects;

/** Coordinates separate owners without pretending the two systems share a transaction. */
final class DiscussionWorkItemService implements DiscussionWorkItems {
    private final JdbcCreationStore store;private final DiscussionDrafts drafts;private final WorkItemCreator creator;private final DiscussionLinks links;
    DiscussionWorkItemService(JdbcCreationStore store,DiscussionDrafts drafts,WorkItemCreator creator,DiscussionLinks links){
        this.store=Objects.requireNonNull(store);this.drafts=Objects.requireNonNull(drafts);this.creator=Objects.requireNonNull(creator);this.links=Objects.requireNonNull(links);
    }
    @Override public Result create(ChatIdentity actor,Command command){
        Objects.requireNonNull(actor);validate(command);
        drafts.prepare(actor,command.conversationId(),command.messageIds());
        String hash=hash(actor,command);String phase=store.reserve(command,hash,ownerHash(actor));
        var item=new DiscussionLinks.WorkItem(command.projectId(),command.operationId());
        if("RESERVED".equals(phase)) {creator.create(actor,item,command.title(),command.type());store.advance(command.operationId(),hash,"RESERVED","CREATED");}
        return link(actor,item,new DiscussionLinks.Source(command.conversationId(),command.messageIds()),hash);
    }
    @Override public Result retryLink(ChatIdentity actor,java.util.UUID operationId){
        Objects.requireNonNull(actor);Objects.requireNonNull(operationId);
        var saved=store.findConfirmed(operationId,ownerHash(actor));
        drafts.prepare(actor,saved.conversation(),saved.messages());
        return link(actor,new DiscussionLinks.WorkItem(saved.project(),operationId),new DiscussionLinks.Source(saved.conversation(),saved.messages()),saved.hash());
    }
    private Result link(ChatIdentity actor,DiscussionLinks.WorkItem item,DiscussionLinks.Source source,String hash){
        boolean linked;
        try {linked=links.link(actor,item,source);}
        catch(DiscussionLinkConflictException conflict){throw conflict;}
        catch(IllegalStateException unavailable){return new Result(item.workItemId(),Stage.CREATED_PENDING);}
        if(!linked)return new Result(item.workItemId(),Stage.CREATED_PENDING);
        store.advance(item.workItemId(),hash,"CREATED","LINKED");return new Result(item.workItemId(),Stage.LINKED);
    }
    private static void validate(Command value){
        if(value==null||value.operationId()==null||value.projectId()==null||value.projectId().isBlank()||value.projectId().length()>128
            ||value.projectId().equals(".")||value.projectId().equals("..")||value.projectId().contains("/")||value.projectId().contains("\\")||value.projectId().contains("%")
            ||value.projectId().chars().anyMatch(Character::isISOControl)||value.title()==null||!value.title().equals(value.title().strip())||value.title().isBlank()
            ||value.title().length()>255||value.title().getBytes(StandardCharsets.UTF_8).length>1020||value.type()==null||!java.util.Set.of("TASK","DEFECT").contains(value.type())
            ||!validId(value.conversationId())||value.messageIds()==null||value.messageIds().isEmpty()||value.messageIds().size()>20
            ||value.messageIds().stream().anyMatch(id->!validId(id))||new java.util.HashSet<>(value.messageIds()).size()!=value.messageIds().size())throw new IllegalArgumentException("Invalid creation request");
    }
    private static boolean validId(String id){return id!=null&&!id.isBlank()&&id.length()<=128&&id.chars().noneMatch(Character::isISOControl);}
    private static String ownerHash(ChatIdentity actor){
        try {var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){write(out,actor.issuer());write(out,actor.tenantId());write(out,actor.subjectId());}
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));}
        catch(java.io.IOException|java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static String hash(ChatIdentity actor,Command command){
        try {var bytes=new ByteArrayOutputStream();try(var out=new DataOutputStream(bytes)){
            for(var value:java.util.List.of(actor.issuer(),actor.tenantId(),actor.subjectId(),command.projectId(),command.title(),command.type(),command.conversationId()))write(out,value);
            out.writeInt(command.messageIds().size());for(var id:command.messageIds())write(out,id);
        }return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));}
        catch(java.io.IOException|java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    private static void write(DataOutputStream out,String value)throws java.io.IOException {byte[] bytes=value.getBytes(StandardCharsets.UTF_8);out.writeInt(bytes.length);out.write(bytes);}
}
