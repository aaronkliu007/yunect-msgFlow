package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemAuthorization;
import com.yunect.msgflow.workflow.api.WorkItemCreator;
import com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import java.net.URI;
import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;
import org.yunect.foundation.oidc.OidcLiveIntrospection;
import org.yunect.foundation.oidc.OidcPrincipal;
import org.yunect.foundation.oidc.OidcResourceServerConfiguration;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** Must be created per authenticated server session; credentials are never stored in links or URLs. */
final class DevFlowWorkItemAuthorization implements WorkItemAuthorization, WorkItemCreator, WorkItemCards.DetailsReader {
    private final JwtDecoder decoder;
    private final URI origin;
    private final TrustedOidcTransport devflow;
    private final Supplier<String> sessionToken;
    DevFlowWorkItemAuthorization(URI issuer,String audience,URI jwks,URI introspection,String clientId,String clientSecret,
            TrustedOidcTransport identity,URI origin,TrustedOidcTransport devflow,Supplier<String> sessionToken) {
        Objects.requireNonNull(identity);this.devflow=Objects.requireNonNull(devflow);this.sessionToken=Objects.requireNonNull(sessionToken);
        if(origin==null||origin.getHost()==null||origin.getRawUserInfo()!=null||origin.getRawQuery()!=null||origin.getRawFragment()!=null
            || !("https".equalsIgnoreCase(origin.getScheme())||"http".equalsIgnoreCase(origin.getScheme()))
            || !(origin.getRawPath()==null||origin.getRawPath().isEmpty()||"/".equals(origin.getRawPath()))
            || origin.getPort()==0 || origin.getPort()>65535) throw new IllegalArgumentException("Invalid DevFlow origin");
        this.origin=origin;
        this.decoder=OidcLiveIntrospection.decoder(OidcResourceServerConfiguration.decoder(issuer,audience,jwks,identity.restTemplate()),
            introspection,clientId,clientSecret,identity.restTemplate());
    }
    @Override public boolean canRead(ChatIdentity actor,DiscussionLinks.WorkItem item) {return check(actor,item,false);}
    @Override public boolean canLink(ChatIdentity actor,DiscussionLinks.WorkItem item) {return check(actor,item,true);}
    @Override public java.util.Optional<WorkItemCards.Details> read(ChatIdentity actor,DiscussionLinks.WorkItem item) {
        Objects.requireNonNull(actor);Objects.requireNonNull(item);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(item.projectId())||item.workItemId()==null)throw new IllegalArgumentException("Invalid work item");
        String raw=verifiedToken(actor);if(raw==null)return java.util.Optional.empty();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",item.projectId(),"work-items",item.workItemId().toString()).build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),DetailsResponse.class);
            var envelope=response.getBody();var result=envelope==null?null:envelope.result();
            if(!response.getStatusCode().is2xxSuccessful()||envelope==null||!Boolean.TRUE.equals(envelope.success())||result==null||result.id()==null
                ||!item.workItemId().equals(result.id().value())||result.project()==null||result.project().tenantId()==null
                ||!actor.tenantId().equals(result.project().tenantId().value())||!item.projectId().equals(result.project().localId())
                ||result.title()==null||result.title().isBlank()||result.title().length()>255||result.type()==null||!java.util.Set.of("TASK","DEFECT").contains(result.type()))
                throw new IllegalStateException("Invalid DevFlow work item response");
            return java.util.Optional.of(new WorkItemCards.Details(result.title(),result.type()));
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403||denied.getStatusCode().value()==404)return java.util.Optional.empty();
            throw new IllegalStateException("DevFlow work item unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow work item unavailable");}
    }
    java.util.Optional<CompletedDraft> completedDraft(ChatIdentity actor,String projectId,java.util.UUID draftId) {
        Objects.requireNonNull(actor);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(projectId)||draftId==null)throw new IllegalArgumentException("Invalid draft");
        String raw=verifiedToken(actor);if(raw==null)throw new WorkItemCreationDeniedException();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",projectId,"discussion-drafts",draftId.toString(),"completion").build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),CompletedDraft.class);var result=response.getBody();
            if(!response.getStatusCode().is2xxSuccessful()||result==null||result.workItemId()==null||!safeIdentifier(result.conversationId())||result.messageIds()==null
                ||result.messageIds().isEmpty()||result.messageIds().size()>20||result.messageIds().stream().anyMatch(value->!safeIdentifier(value))
                ||new java.util.HashSet<>(result.messageIds()).size()!=result.messageIds().size())throw new IllegalStateException("Invalid DevFlow draft completion");
            return java.util.Optional.of(new CompletedDraft(result.workItemId(),result.conversationId(),java.util.List.copyOf(result.messageIds())));
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==404)return java.util.Optional.empty();
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403)throw new WorkItemCreationDeniedException();
            throw new IllegalStateException("DevFlow completion unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow completion unavailable");}
    }
    java.util.Optional<StoredDraft> findDraft(ChatIdentity actor,String projectId,java.util.UUID draftId) {
        Objects.requireNonNull(actor);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(projectId)||draftId==null)throw new IllegalArgumentException("Invalid draft");
        String raw=verifiedToken(actor);if(raw==null)throw new WorkItemCreationDeniedException();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",projectId,"discussion-drafts",draftId.toString()).build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),StoredDraftResponse.class);var result=response.getBody();
            if(!response.getStatusCode().is2xxSuccessful()||result==null||!draftId.equals(result.id())||result.project()==null||result.project().tenantId()==null
                ||!actor.tenantId().equals(result.project().tenantId().value())||!projectId.equals(result.project().localId())||!safeIdentifier(result.conversationId())
                ||result.messageIds()==null||result.messageIds().isEmpty()||result.messageIds().size()>20||result.messageIds().stream().anyMatch(value->!safeIdentifier(value))
                ||new java.util.HashSet<>(result.messageIds()).size()!=result.messageIds().size())throw new IllegalStateException("Invalid DevFlow draft response");
            return java.util.Optional.of(new StoredDraft(result.conversationId(),java.util.List.copyOf(result.messageIds())));
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==404)return java.util.Optional.empty();
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403)throw new WorkItemCreationDeniedException();
            throw new IllegalStateException("DevFlow draft unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow draft unavailable");}
    }
    void sendDraft(ChatIdentity actor,java.util.UUID id,String projectId,String text,String conversationId,java.util.List<String> messageIds) {
        Objects.requireNonNull(actor);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(projectId)||id==null||text==null||text.length()>16384
            ||text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>65532||!safeIdentifier(conversationId)||messageIds==null||messageIds.isEmpty()||messageIds.size()>20
            ||messageIds.stream().anyMatch(value->!safeIdentifier(value))||new java.util.HashSet<>(messageIds).size()!=messageIds.size())
            throw new IllegalArgumentException("Invalid draft");
        String raw=verifiedToken(actor);if(raw==null)throw new WorkItemCreationDeniedException();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",projectId,"discussion-drafts",id.toString()).build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.PUT,new HttpEntity<>(new DraftInput(text,conversationId,java.util.List.copyOf(messageIds)),headers),Void.class);
            if(response.getStatusCode().value()!=204)throw new IllegalStateException("Invalid DevFlow draft response");
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403||denied.getStatusCode().value()==404)throw new WorkItemCreationDeniedException();
            if(denied.getStatusCode().value()==409)throw new com.yunect.msgflow.workflow.api.DiscussionCreationConflictException();
            throw new IllegalStateException("DevFlow draft unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow draft unavailable");}
    }
    ProjectChoices creatableProjects(ChatIdentity actor,String after) {
        Objects.requireNonNull(actor);
        if(!safePathSegment(actor.tenantId()) || (after!=null&&(after.isBlank()||after.length()>512||after.chars().anyMatch(Character::isISOControl))))
            throw new IllegalArgumentException("Invalid project cursor");
        String raw=verifiedToken(actor);if(raw==null)throw new WorkItemCreationDeniedException();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects","page").queryParam("limit",20);
        if(after!=null)uri.queryParam("after",after);
        var headers=new HttpHeaders();headers.setBearerAuth(raw);
        try {
            var response=devflow.restTemplate().exchange(uri.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),ProjectPageResponse.class);
            var envelope=response.getBody();var page=envelope==null?null:envelope.result();
            if(!response.getStatusCode().is2xxSuccessful()||envelope==null||!Boolean.TRUE.equals(envelope.success())||page==null||page.items()==null||page.items().size()>20
                ||(page.nextCursor()!=null&&(page.nextCursor().isBlank()||page.nextCursor().length()>512||page.nextCursor().chars().anyMatch(Character::isISOControl))))
                throw new IllegalStateException("Invalid DevFlow project response");
            var choices=new java.util.ArrayList<ProjectChoice>();
            var seen=new java.util.HashSet<String>();
            for(var entry:page.items()) {
                if(entry==null||entry.project()==null||entry.project().tenantId()==null||!actor.tenantId().equals(entry.project().tenantId().value())
                    ||!safePathSegment(entry.project().localId())||!seen.add(entry.project().localId())||entry.name()==null||entry.name().isBlank()||entry.name().length()>255)
                    throw new IllegalStateException("Invalid DevFlow project response");
                var project=entry.project().localId();
                var permissionsUri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",project,"my-permissions").build().encode().toUri();
                PermissionResponse permission;
                try {permission=devflow.restTemplate().exchange(permissionsUri,HttpMethod.GET,new HttpEntity<Void>(headers),PermissionResponse.class).getBody();}
                catch(HttpClientErrorException denied){if(denied.getStatusCode().value()==403||denied.getStatusCode().value()==404)continue;throw denied;}
                if(permission==null||!Boolean.TRUE.equals(permission.success())||permission.result()==null||permission.result().stream().anyMatch(Objects::isNull))
                    throw new IllegalStateException("Invalid DevFlow permission response");
                if(permission.result().contains("VIEW")&&permission.result().contains("CREATE_WORK_ITEM")&&permission.result().contains("UPDATE_WORK_ITEM"))choices.add(new ProjectChoice(project,entry.name()));
            }
            return new ProjectChoices(java.util.List.copyOf(choices),page.nextCursor());
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403)throw new WorkItemCreationDeniedException();
            throw new IllegalStateException("DevFlow project lookup unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow project lookup unavailable");}
    }
    private boolean check(ChatIdentity actor,DiscussionLinks.WorkItem item,boolean link) {
        Objects.requireNonNull(actor);Objects.requireNonNull(item);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(item.projectId())||item.workItemId()==null)
            throw new IllegalArgumentException("Invalid work item");
        String raw=verifiedToken(actor);if(raw==null)return false;
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",item.projectId(),"work-items",item.workItemId().toString(),"discussion-access").build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),Access.class);
            var access=response.getBody();
            if(!response.getStatusCode().is2xxSuccessful()||access==null||access.canRead()==null||access.canLink()==null||access.canLink()&&!access.canRead())
                throw new IllegalStateException("Invalid DevFlow authorization response");
            return access.canRead()&&(!link||access.canLink());
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403||denied.getStatusCode().value()==404)return false;
            throw new IllegalStateException("DevFlow authorization unavailable");
        } catch(RestClientException failure) {throw new IllegalStateException("DevFlow authorization unavailable");}
    }
    @Override public void create(ChatIdentity actor,DiscussionLinks.WorkItem item,String title,String type) {
        Objects.requireNonNull(actor);Objects.requireNonNull(item);
        if(!safePathSegment(actor.tenantId())||!safePathSegment(item.projectId())||item.workItemId()==null
            ||title==null||title.isBlank()||!title.equals(title.strip())||title.length()>255||title.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>1020||type==null||!java.util.Set.of("TASK","DEFECT").contains(type))
            throw new IllegalArgumentException("Invalid work item creation");
        String raw=verifiedToken(actor);if(raw==null)throw new WorkItemCreationDeniedException();
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","v1","tenants",actor.tenantId(),"projects",item.projectId(),"work-items").build().encode().toUri();
        var headers=new HttpHeaders();headers.setBearerAuth(raw);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        try {
            var response=devflow.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<>(new CreateInput(item.workItemId(),title,type),headers),CreateResponse.class);
            var result=response.getBody();var created=result==null?null:result.result();
            if(!response.getStatusCode().is2xxSuccessful()||result==null||!Boolean.TRUE.equals(result.success())||created==null||created.id()==null
                ||!item.workItemId().equals(created.id().value())||created.project()==null||created.project().tenantId()==null
                ||!actor.tenantId().equals(created.project().tenantId().value())||!item.projectId().equals(created.project().localId())||!type.equals(created.type()))
                throw new IllegalStateException("Invalid DevFlow creation response");
        } catch(HttpClientErrorException denied) {
            if(denied.getStatusCode().value()==401||denied.getStatusCode().value()==403||denied.getStatusCode().value()==404)throw new WorkItemCreationDeniedException();
            if(denied.getStatusCode().value()==409)throw new com.yunect.msgflow.workflow.api.DiscussionCreationConflictException();
            throw new IllegalStateException("DevFlow creation unavailable");
        } catch(RestClientException failure){throw new IllegalStateException("DevFlow creation unavailable");}
    }
    private String verifiedToken(ChatIdentity actor) {
        final String raw;
        try {raw=sessionToken.get();} catch(RuntimeException unavailable) {throw new IllegalStateException("DevFlow session unavailable");}
        if(raw==null||raw.isBlank()||raw.length()>16384)return null;
        try {
            var jwt=decoder.decode(raw);var principal=OidcPrincipal.fromJwt(jwt);Object sid=jwt.getClaims().get("sid");
            if(!(sid instanceof String s)||s.isBlank()||s.length()>256||s.chars().anyMatch(Character::isISOControl)
                ||!actor.issuer().equals(principal.issuer().toASCIIString())||!actor.tenantId().equals(principal.tenantId())||!actor.subjectId().equals(principal.subjectId()))return null;
        } catch(BadJwtException invalid) {return null;}
        catch(JwtException unavailable) {throw new IllegalStateException("Identity status unavailable");}
        catch(IllegalArgumentException|NullPointerException invalid) {return null;}
        return raw;
    }
    public record CreateInput(java.util.UUID id,String title,String type) { }
    public record CreateResponse(Boolean success,Created result) { }
    public record Created(ItemId id,Project project,String type) { }
    public record DetailsResponse(Boolean success,ItemDetails result) { }
    public record ItemDetails(ItemId id,Project project,String title,String type) { }
    public record ItemId(java.util.UUID value) { }
    public record Project(Tenant tenantId,String localId) { }
    public record Tenant(String value) { }
    public record ProjectChoice(String id,String name) { }
    public record ProjectChoices(java.util.List<ProjectChoice> items,String nextCursor) { }
    public record ProjectPageResponse(Boolean success,ProjectPage result) { }
    public record ProjectPage(java.util.List<ProjectEntry> items,String nextCursor) { }
    public record ProjectEntry(Project project,String name) { }
    public record PermissionResponse(Boolean success,java.util.List<String> result) { }
    public record DraftInput(String text,String conversationId,java.util.List<String> messageIds) { }
    public record CompletedDraft(java.util.UUID workItemId,String conversationId,java.util.List<String> messageIds) { }
    public record StoredDraft(String conversationId,java.util.List<String> messageIds) { }
    public record StoredDraftResponse(java.util.UUID id,Project project,String conversationId,java.util.List<String> messageIds) { }
    private static boolean safeIdentifier(String value) {return value!=null&&!value.isBlank()&&value.length()<=128&&value.chars().noneMatch(Character::isISOControl);}
    private static boolean safePathSegment(String value) {
        return value!=null && !value.isBlank() && value.length()<=128 && !value.equals(".") && !value.equals("..")
            && value.indexOf('/')<0 && value.indexOf('\\')<0 && value.indexOf('%')<0
            && value.chars().noneMatch(Character::isISOControl);
    }
    public record Access(Boolean canRead,Boolean canLink) { }
}
