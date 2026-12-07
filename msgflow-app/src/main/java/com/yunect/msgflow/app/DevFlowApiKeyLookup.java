package com.yunect.msgflow.app;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.web.util.UriComponentsBuilder;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** A per-request DevFlow credential; no identity or database is shared between products. */
final class DevFlowApiKeyLookup implements AutoCloseable {
    private final URI origin;
    private final TrustedOidcTransport transport;
    DevFlowApiKeyLookup(URI origin, TrustedOidcTransport transport) {
        if (origin == null || origin.getHost() == null || origin.getRawUserInfo() != null || origin.getRawQuery() != null
                || origin.getRawFragment() != null || !(origin.getRawPath() == null || origin.getRawPath().isEmpty() || "/".equals(origin.getRawPath()))
                || !("https".equalsIgnoreCase(origin.getScheme()) || "http".equalsIgnoreCase(origin.getScheme())))
            throw new IllegalArgumentException("Invalid DevFlow origin");
        this.origin = origin; this.transport = transport;
    }
    DevFlowWorkItemAuthorization.ItemDetails workItem(String key, String tenant, String project, UUID id) {
        if (key == null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || id == null)
            throw new IllegalArgumentException("Invalid lookup");
        var uri = UriComponentsBuilder.fromUri(origin).pathSegment("api", "open", "v1", "tenants", tenant, "projects", project,
                "work-items", id.toString()).build().encode().toUri();
        var headers = new HttpHeaders(); headers.set("X-API-Key", key);
        var body = transport.restTemplate().exchange(uri, HttpMethod.GET, new HttpEntity<Void>(headers),
                DevFlowWorkItemAuthorization.DetailsResponse.class).getBody();
        var item = body == null ? null : body.result();
        if (body == null || !Boolean.TRUE.equals(body.success()) || item == null || item.id() == null || !id.equals(item.id().value())
                || item.project() == null || item.project().tenantId() == null || !tenant.equals(item.project().tenantId().value())
                || !project.equals(item.project().localId()) || item.title() == null || item.title().isBlank()
                || item.title().length() > 255 || !List.of("TASK", "DEFECT").contains(item.type()))
            throw new IllegalStateException("Invalid DevFlow response");
        return item;
    }
    record DiscussionConfirm(UUID grantId,String secret,UUID workItemId,String title,String type,String description) { @Override public String toString(){return "DiscussionConfirm[redacted]";} }
    record DiscussionReceipt(UUID workItemId,String state) { }
    record DiscussionPublication(UUID grantId,String secret,UUID workItemId) { @Override public String toString(){return "DiscussionPublication[redacted]";} }
    void publishDiscussion(String key,String tenant,String project,DiscussionPublication input) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || input==null || input.grantId()==null || input.grantId().version()!=4 || input.workItemId()==null
            || input.secret()==null || !input.secret().matches("grant1-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}"))throw new IllegalArgumentException("Invalid discussion publication");
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"msgflow-discussions","publish").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var response=transport.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<>(input,headers),Void.class);
        if(response.getStatusCode().value()!=204)throw new IllegalStateException("Invalid publication response");
    }
    DiscussionReceipt confirmDiscussion(String key,String tenant,String project,DiscussionConfirm input) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || input==null || input.grantId()==null || input.grantId().version()!=4 || input.workItemId()==null
            || input.secret()==null || !input.secret().matches("grant1-[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}") || !validName(input.title())
            || input.type()==null || !List.of("TASK","DEFECT").contains(input.type()) || input.description()==null || input.description().length()>16384 || input.description().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>65532)
            throw new IllegalArgumentException("Invalid discussion confirmation");
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"msgflow-discussions","confirm").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var result=transport.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<>(input,headers),DiscussionReceipt.class).getBody();
        if(result==null || !input.workItemId().equals(result.workItemId()) || result.state()==null || !Set.of("LINKED","CREATED_PENDING").contains(result.state()))throw new IllegalStateException("Invalid DevFlow confirmation");
        return result;
    }
    record CreateInput(UUID id,String title,String type) { }
    record RequirementCreateInput(UUID id,String title,String description) { @Override public String toString(){return "RequirementCreateInput[redacted]";} }
    record CreatedRequirement(UUID id,ProjectRef project,long version,String title,String description) { @Override public String toString(){return "CreatedRequirement[redacted]";} }
    record CreatedRequirementEnvelope(Boolean success,CreatedRequirement result) { }
    void authorizeRequirementLink(String key,String tenant,String project,UUID id) {
        validRequirementTarget(key,tenant,project,id);
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"requirements",id.toString(),"discussion-link-access").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var response=transport.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<Void>(headers),Void.class);
        if(response.getStatusCode().value()!=204)throw new IllegalStateException("Invalid DevFlow authorization response");
    }
    void authorizeRequirementRead(String key,String tenant,String project,UUID id) {
        validRequirementTarget(key,tenant,project,id);
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"requirements",id.toString()).build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var body=transport.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),CreatedRequirementEnvelope.class).getBody();var item=body==null?null:body.result();
        if(body==null || !Boolean.TRUE.equals(body.success()) || item==null || !id.equals(item.id()) || item.project()==null || item.project().tenantId()==null || !tenant.equals(item.project().tenantId().value()) || !project.equals(item.project().localId()) || item.version()<1 || !validName(item.title()))throw new IllegalStateException("Invalid DevFlow response");
    }
    private static void validRequirementTarget(String key,String tenant,String project,UUID id) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || id==null)throw new IllegalArgumentException("Invalid requirement target");
    }
    CreatedRequirement createRequirement(String key,String tenant,String project,UUID id,String title,String description) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || id==null || !validName(title)
            || description==null || description.length()>262144 || description.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>262144)
            throw new IllegalArgumentException("Invalid requirement creation request");
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"requirements").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var body=transport.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<>(new RequirementCreateInput(id,title,description),headers),CreatedRequirementEnvelope.class).getBody();
        var item=body==null?null:body.result();
        if(body==null || !Boolean.TRUE.equals(body.success()) || item==null || !id.equals(item.id()) || item.project()==null || item.project().tenantId()==null
            || !tenant.equals(item.project().tenantId().value()) || !project.equals(item.project().localId()) || item.version()!=1 || !title.equals(item.title()) || !description.equals(item.description()))
            throw new IllegalStateException("Invalid DevFlow response");
        return item;
    }
    DevFlowWorkItemAuthorization.ItemDetails create(String key,String tenant,String project,UUID id,String title,String type) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || id==null || !validName(title) || type==null || !List.of("TASK","DEFECT").contains(type))
            throw new IllegalArgumentException("Invalid creation request");
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"work-items").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
        var body=transport.restTemplate().exchange(uri,HttpMethod.POST,new HttpEntity<>(new CreateInput(id,title,type),headers),DevFlowWorkItemAuthorization.DetailsResponse.class).getBody();
        var item=body==null?null:body.result();
        if(body==null || !Boolean.TRUE.equals(body.success()) || item==null || item.id()==null || !id.equals(item.id().value()) || item.project()==null || item.project().tenantId()==null
            || !tenant.equals(item.project().tenantId().value()) || !project.equals(item.project().localId()) || !validName(item.title()) || !type.equals(item.type()))
            throw new IllegalStateException("Invalid DevFlow response");
        return item;
    }
    record SearchHit(UUID id,String code,String title,String type) { }
    record Identity(UUID accountId,String username,Set<String> scopes) { }
    Identity identity(String key) {
        validDirectoryRequest(key,null);
        var uri=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","me").build().encode().toUri();
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var result=transport.restTemplate().exchange(uri,HttpMethod.GET,new HttpEntity<Void>(headers),Identity.class).getBody();
        if(result==null || result.accountId()==null || result.username()==null || !result.username().matches("[a-z0-9][a-z0-9._-]{0,63}")
          || result.scopes()==null || result.scopes().isEmpty() || result.scopes().size()>50
          || result.scopes().stream().anyMatch(s->s==null || !s.matches("[a-z][a-z0-9-]{0,63}:[a-z][a-z0-9-]{0,63}")))
            throw new IllegalStateException("Invalid DevFlow identity");
        return new Identity(result.accountId(),result.username(),Set.copyOf(result.scopes()));
    }
    record SearchResult(List<SearchHit> items,UUID nextCursor) { }
    record SearchEnvelope(Boolean success,SearchResult result) { }
    record RequirementHit(UUID id,String code,String title,long version) { }
    record RequirementResult(List<RequirementHit> items,String nextCursor) { }
    record RequirementEnvelope(Boolean success,RequirementResult result) { }
    record IdValue(String value) { }
    record TenantRow(IdValue id,String name) { }
    record TenantPage(List<TenantRow> items,String nextCursor,Boolean incomplete) { }
    record TenantEnvelope(Boolean success,TenantPage result) { }
    record ProjectRef(IdValue tenantId,String localId) { }
    record ProjectRow(ProjectRef project,String name) { }
    record ProjectPage(List<ProjectRow> items,String nextCursor) { }
    record ProjectEnvelope(Boolean success,ProjectPage result) { }
    record InvitationCursor(String ownerTenant,String projectId,UUID id) { }
    record InvitedPage(List<ProjectRow> items,InvitationCursor nextCursor) { }
    record InvitedEnvelope(Boolean success,InvitedPage result) { }
    record InvitedChoice(String tenant,String id,String name) { }
    record InvitedChoices(List<InvitedChoice> items,InvitationCursor nextCursor) { public InvitedChoices { items=List.copyOf(items); } }
    InvitedChoices invited(String key,String home,InvitationCursor after) {
        validDirectoryRequest(key,null);if(!safe(home) || after!=null && (!safe(after.ownerTenant()) || !safe(after.projectId()) || after.id()==null))throw new IllegalArgumentException("Invalid invitation cursor");
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",home,"invited-projects").queryParam("limit",50);
        if(after!=null)builder.queryParam("afterTenant",after.ownerTenant()).queryParam("afterProject",after.projectId()).queryParam("afterId",after.id());
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var response=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),InvitedEnvelope.class).getBody();
        var page=response==null?null:response.result();var cursor=page==null?null:page.nextCursor();
        if(response==null || !Boolean.TRUE.equals(response.success()) || page==null || page.items()==null || page.items().size()>50
          || cursor!=null && (!safe(cursor.ownerTenant()) || !safe(cursor.projectId()) || cursor.id()==null || cursor.equals(after))
          || page.items().stream().anyMatch(x->x==null || x.project()==null || x.project().tenantId()==null || !safe(x.project().tenantId().value()) || !safe(x.project().localId()) || !validName(x.name())))throw new IllegalStateException("Invalid DevFlow directory");
        return new InvitedChoices(page.items().stream().map(x->new InvitedChoice(x.project().tenantId().value(),x.project().localId(),x.name())).toList(),cursor);
    }
    record Choice(String id,String name) { }
    record Choices(List<Choice> items,String nextCursor,boolean incomplete) { public Choices { items=List.copyOf(items); } }
    Choices tenants(String key,String after) {
        validDirectoryRequest(key,after);
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants").queryParam("limit",50);
        if(after!=null)builder.queryParam("after",after);
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var response=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),TenantEnvelope.class).getBody();
        var page=response==null?null:response.result();
        if(response==null || !Boolean.TRUE.equals(response.success()) || page==null || page.items()==null || page.items().size()>50 || page.incomplete()==null
          || page.nextCursor()!=null && (!safe(page.nextCursor()) || page.nextCursor().equals(after))
          || page.items().stream().anyMatch(x->x==null || x.id()==null || !safe(x.id().value()) || !validName(x.name())))throw new IllegalStateException("Invalid DevFlow directory");
        return new Choices(page.items().stream().map(x->new Choice(x.id().value(),x.name())).toList(),page.nextCursor(),page.incomplete());
    }
    Choices projects(String key,String tenant,String after) {
        validDirectoryRequest(key,after);if(!safe(tenant))throw new IllegalArgumentException("Invalid tenant");
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects").queryParam("limit",50);
        if(after!=null)builder.queryParam("after",after);
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var response=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),ProjectEnvelope.class).getBody();
        var page=response==null?null:response.result();
        if(response==null || !Boolean.TRUE.equals(response.success()) || page==null || page.items()==null || page.items().size()>50
          || page.nextCursor()!=null && (!safe(page.nextCursor()) || page.nextCursor().equals(after))
          || page.items().stream().anyMatch(x->x==null || x.project()==null || x.project().tenantId()==null || !tenant.equals(x.project().tenantId().value()) || !safe(x.project().localId()) || !validName(x.name())))throw new IllegalStateException("Invalid DevFlow directory");
        return new Choices(page.items().stream().map(x->new Choice(x.project().localId(),x.name())).toList(),page.nextCursor(),false);
    }
    private static void validDirectoryRequest(String key,String after){if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || after!=null && !safe(after))throw new IllegalArgumentException("Invalid directory request");}
    private static boolean validName(String name){return name!=null && !name.isBlank() && name.length()<=255 && name.chars().noneMatch(Character::isISOControl);}
    RequirementResult searchTestCases(String key,String tenant,String project,String query,UUID after) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project) || query==null || query.isBlank() || query.length()>120) throw new IllegalArgumentException("Invalid lookup");
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"test-cases","search").queryParam("q",query);
        if(after!=null)builder.queryParam("after",after);
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var envelope=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),RequirementEnvelope.class).getBody();
        var result=envelope==null?null:envelope.result();
        if(envelope==null || !Boolean.TRUE.equals(envelope.success()) || result==null || result.items()==null || result.items().size()>25
            || result.nextCursor()!=null && (!safe(result.nextCursor()) || !validUuid(result.nextCursor()) || result.nextCursor().equals(after==null?null:after.toString()))
            || result.items().stream().anyMatch(item->item==null || item.id()==null || !validName(item.title()) || item.code()==null || !item.code().matches("CASE-[0-9]{5,}") || item.version()<1))
            throw new IllegalStateException("Invalid DevFlow response");
        return new RequirementResult(List.copyOf(result.items()),result.nextCursor());
    }
    private static boolean validUuid(String value){try{return UUID.fromString(value).toString().equalsIgnoreCase(value);}catch(IllegalArgumentException invalid){return false;}}
    RequirementResult searchRequirements(String key,String tenant,String project,String query,String after) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project)
                || query==null || query.isBlank() || query.length()>120 || (after!=null && !safe(after))) throw new IllegalArgumentException("Invalid lookup");
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"requirements","search").queryParam("q",query);
        if(after!=null)builder.queryParam("after",after);
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var envelope=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),RequirementEnvelope.class).getBody();
        var result=envelope==null?null:envelope.result();
        if(envelope==null || !Boolean.TRUE.equals(envelope.success()) || result==null || result.items()==null || result.items().size()>25
                || (result.nextCursor()!=null && (!safe(result.nextCursor()) || result.nextCursor().equals(after)))
                || result.items().stream().anyMatch(item->item==null || item.id()==null || item.title()==null || item.title().isBlank()
                    || item.title().length()>255 || item.code()==null || !item.code().matches("REQ-[0-9]{5,}") || item.version()<1))
            throw new IllegalStateException("Invalid DevFlow response");
        return new RequirementResult(List.copyOf(result.items()),result.nextCursor());
    }
    SearchResult search(String key,String tenant,String project,String query,UUID before) {
        if(key==null || !key.matches("dfk_[A-Za-z0-9_-]{43}") || !safe(tenant) || !safe(project)
                || query==null || query.isBlank() || query.length()>120) throw new IllegalArgumentException("Invalid lookup");
        var builder=UriComponentsBuilder.fromUri(origin).pathSegment("api","open","v1","tenants",tenant,"projects",project,"work-items","search")
                .queryParam("q",query);
        if(before!=null)builder.queryParam("before",before);
        var headers=new HttpHeaders();headers.set("X-API-Key",key);
        var envelope=transport.restTemplate().exchange(builder.build().encode().toUri(),HttpMethod.GET,new HttpEntity<Void>(headers),SearchEnvelope.class).getBody();
        var result=envelope==null?null:envelope.result();
        if(envelope==null || !Boolean.TRUE.equals(envelope.success()) || result==null || result.items()==null || result.items().size()>25
                || (result.nextCursor()!=null && result.nextCursor().equals(before))
                || result.items().stream().anyMatch(item->item==null || item.id()==null || item.title()==null || item.title().isBlank()
                    || item.title().length()>255 || item.code()==null || !item.code().matches("(?:TASK|BUG)-[0-9]{5,}")
                    || !("TASK".equals(item.type()) && item.code().startsWith("TASK-") || "DEFECT".equals(item.type()) && item.code().startsWith("BUG-"))))
            throw new IllegalStateException("Invalid DevFlow response");
        return new SearchResult(List.copyOf(result.items()),result.nextCursor());
    }
    private static boolean safe(String value) {
        return value != null && !value.isBlank() && value.length() <= 128 && !value.equals(".") && !value.equals("..")
                && value.indexOf('/') < 0 && value.indexOf('\\') < 0 && value.indexOf('%') < 0
                && value.chars().noneMatch(Character::isISOControl);
    }
    @Override public void close() throws IOException { transport.close(); }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(prefix = "msgflow.devflow.apikey", name = "enabled", havingValue = "true")
    static class ConfigurationForApiKey {
        @Bean(destroyMethod = "close") DevFlowApiKeyLookup devFlowApiKeyLookup(Environment env) {
            var origin = URI.create(env.getRequiredProperty("msgflow.devflow.origin"));
            String configured = env.getProperty("msgflow.devflow.networks", "");
            List<String> networks = configured.isBlank() ? List.of() : Arrays.stream(configured.split(",", -1)).map(String::strip).toList();
            return new DevFlowApiKeyLookup(origin, new TrustedOidcTransport(Map.of(origin, networks), Map.of()));
        }
    }
}
