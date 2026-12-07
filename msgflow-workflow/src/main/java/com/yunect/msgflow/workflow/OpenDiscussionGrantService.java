package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import com.yunect.msgflow.workflow.api.DiscussionCreationConflictException;
import com.yunect.msgflow.workflow.api.DiscussionGrantOwnerStatus;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.OpenDiscussionGrants;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.yunect.foundation.security.PasswordHasher;

/** 用户授权指定产品读取选中讨论，所有读取重新检查发起人与消息权限。 */
public final class OpenDiscussionGrantService implements OpenDiscussionGrants {
    private final JdbcOpenDiscussionGrantStore store;private final JdbcExternalDiscussionLinkStore links;private final PasswordHasher passwords;private final MessageSelectionAccess messages;private final DiscussionGrantOwnerStatus owners;private final Clock clock;private final com.yunect.msgflow.core.api.MessageWriter writer;private final com.yunect.msgflow.core.api.MessageAccess access;
    public OpenDiscussionGrantService(JdbcOpenDiscussionGrantStore store,JdbcExternalDiscussionLinkStore links,PasswordHasher passwords,MessageSelectionAccess messages,DiscussionGrantOwnerStatus owners,Clock clock){this(store,links,passwords,messages,owners,clock,null,null);}
    public OpenDiscussionGrantService(JdbcOpenDiscussionGrantStore store,JdbcExternalDiscussionLinkStore links,PasswordHasher passwords,MessageSelectionAccess messages,DiscussionGrantOwnerStatus owners,Clock clock,com.yunect.msgflow.core.api.MessageWriter writer,com.yunect.msgflow.core.api.MessageAccess access){this.store=Objects.requireNonNull(store);this.links=Objects.requireNonNull(links);this.passwords=Objects.requireNonNull(passwords);this.messages=Objects.requireNonNull(messages);this.owners=Objects.requireNonNull(owners);this.clock=Objects.requireNonNull(clock);this.writer=writer;this.access=access;}
    @Override public boolean create(ChatIdentity actor,UUID id,String secret,String clientId,Source source,String editableText) {
        Objects.requireNonNull(actor);validate(id,secret);text(clientId,128);validate(source);validateText(editableText);
        if(!owners.active(actor)||readMessages(actor,source).isEmpty())return false;
        var existing=store.find(id);if(existing.isPresent())return same(existing.get(),actor,clientId,source,secret,editableText);
        char[] key=secret.toCharArray();String hash;try{hash=passwords.hash(key);}finally{Arrays.fill(key,'\0');}
        if(!owners.active(actor)||readMessages(actor,source).isEmpty())return false;
        var grant=new JdbcOpenDiscussionGrantStore.Grant(id,actor,clientId,source,hash,editableText,clock.instant().truncatedTo(ChronoUnit.MICROS).plusSeconds(900));
        if(store.insert(grant))return true;
        return same(store.find(id).orElseThrow(()->new IllegalStateException("Discussion grant unavailable")),actor,clientId,source,secret,editableText);
    }
    @Override public Optional<Draft> read(String clientId,String tenantId,UUID id,String secret) {
        text(clientId,128);text(tenantId,128);validate(id,secret);var found=store.find(id);if(found.isEmpty())return Optional.empty();var grant=found.get();
        if(!grant.clientId().equals(clientId)||!grant.owner().tenantId().equals(tenantId)||!grant.expiresAt().isAfter(clock.instant())||!verify(secret,grant.tokenHash())||!owners.active(grant.owner()))return Optional.empty();
        return readMessages(grant.owner(),grant.discussion()).map(previews->new Draft(grant.discussion(),previews,grant.editableText()));
    }
    @Override public boolean complete(String clientId,String tenantId,UUID id,String secret,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item) {
        validateItem(item);var draft=read(clientId,tenantId,id,secret);if(draft.isEmpty())return false;
        var grant=store.find(id).orElseThrow(()->new IllegalStateException("Discussion grant unavailable"));
        if(!owners.active(grant.owner())||readMessages(grant.owner(),grant.discussion()).isEmpty())return false;
        links.put(grant.owner(),item,grant.discussion());return true;
    }
    @Override public boolean publish(String clientId,String tenantId,UUID id,String secret,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item) {
        validateItem(item);var draft=read(clientId,tenantId,id,secret);if(draft.isEmpty())return false;
        var grant=store.find(id).orElseThrow(()->new IllegalStateException("Discussion grant unavailable"));var source=grant.discussion();
        if(!owners.active(grant.owner())||readMessages(grant.owner(),source).isEmpty()||links.find(grant.owner(),item).filter(source::equals).isEmpty())return false;
        if(writer==null||access==null)throw new IllegalStateException("Discussion publication unavailable");
        String messageId=publicationId(grant.owner(),source,item),content=workItemUrl(item);
        if(access.readVisiblePreview(grant.owner(),source.conversationId(),messageId).filter(content::equals).isPresent())return true;
        try{return writer.send(grant.owner(),source.conversationId(),messageId,content).isPresent();}
        catch(com.yunect.msgflow.core.api.MessageConflictException conflict){if(access.readVisiblePreview(grant.owner(),source.conversationId(),messageId).filter(content::equals).isPresent())return true;throw conflict;}
    }
    private static String workItemUrl(com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item){return item.productOrigin()+"/#/work-item?tenant="+encode(item.tenantId())+"&project="+encode(item.projectId())+"&id="+item.workItemId();}
    private static String encode(String value){return java.net.URLEncoder.encode(value,java.nio.charset.StandardCharsets.UTF_8);}
    private static String publicationId(ChatIdentity actor,Source source,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item){
        try{var digest=java.security.MessageDigest.getInstance("SHA-256");for(String part:List.of("msgflow-work-item-publication-v1",actor.issuer(),actor.tenantId(),source.conversationId(),item.productOrigin(),item.tenantId(),item.projectId(),item.workItemId().toString())){byte[] bytes=part.getBytes(java.nio.charset.StandardCharsets.UTF_8);digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array());digest.update(bytes);}return "work-item-"+java.util.HexFormat.of().formatHex(digest.digest());}
        catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    @Override public Optional<Source> source(String tenantId,com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item) {
        text(tenantId,128);validateItem(item);
        return links.find(new ChatIdentity("https://msgflow.local",tenantId,"product-api"),item);
    }
    private static void validateItem(com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem item) {
        if(item==null||item.workItemId()==null)throw new IllegalArgumentException("Invalid work item");
        text(item.productOrigin(),255);text(item.tenantId(),128);text(item.projectId(),128);
        var uri=java.net.URI.create(item.productOrigin());if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||!(uri.getRawPath()==null||uri.getRawPath().isEmpty()))throw new IllegalArgumentException("Invalid origin");
    }
    private boolean same(JdbcOpenDiscussionGrantStore.Grant grant,ChatIdentity actor,String client,Source source,String secret,String editableText) {
        if(!grant.owner().equals(actor)||!grant.clientId().equals(client)||!grant.discussion().equals(source)||!grant.editableText().equals(editableText)||!verify(secret,grant.tokenHash())||!grant.expiresAt().isAfter(clock.instant()))throw new DiscussionCreationConflictException();return true;
    }
    private boolean verify(String secret,String hash){char[] value=secret.toCharArray();try{return passwords.verify(value,hash);}finally{Arrays.fill(value,'\0');}}
    private Optional<List<String>> readMessages(ChatIdentity actor,Source source){
        var result=Objects.requireNonNull(messages.readVisiblePreviews(actor,source.conversationId(),source.messageIds()));if(result.isEmpty())return Optional.empty();
        var values=result.get();if(values.size()!=source.messageIds().size()||values.stream().anyMatch(value->value==null||value.length()>1000)||values.stream().mapToLong(String::length).sum()>20000)throw new IllegalStateException("Invalid discussion source");return Optional.of(List.copyOf(values));
    }
    private static void validateText(String value){if(value==null||value.length()>16384||value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>65532)throw new IllegalArgumentException("Invalid draft text");}
    private static void validate(UUID id,String secret){if(id==null||id.version()!=4||id.variant()!=2||secret==null||!secret.matches("grant1-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))throw new IllegalArgumentException("Invalid grant");}
    private static void validate(Source source){if(source==null)throw new IllegalArgumentException("Invalid source");text(source.conversationId(),128);if(source.messageIds().isEmpty()||source.messageIds().size()>20||new HashSet<>(source.messageIds()).size()!=source.messageIds().size())throw new IllegalArgumentException("Invalid selection");source.messageIds().forEach(id->text(id,128));}
    private static void text(String value,int max){if(value==null||value.isBlank()||value.length()>max||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid value");}
}
