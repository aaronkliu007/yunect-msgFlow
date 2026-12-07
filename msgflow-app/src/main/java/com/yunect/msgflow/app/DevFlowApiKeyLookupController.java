package com.yunect.msgflow.app;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/** Each caller supplies their own DevFlow key; it is neither persisted nor returned. */
@RestController
@ConditionalOnProperty(prefix = "msgflow.devflow.apikey", name = "enabled", havingValue = "true")
final class DevFlowApiKeyLookupController {
    private final DevFlowApiKeyLookup lookup;
    private final DraftHandoffLink destinations;
    DevFlowApiKeyLookupController(DevFlowApiKeyLookup lookup,@Value("${msgflow.devflow.web-origin}") String origin) { this.lookup = lookup; this.destinations=new DraftHandoffLink(origin); }
    record Capability(boolean available,String origin) { }
    @PostMapping("/api/devflow/open/me") ResponseEntity<DevFlowApiKeyLookup.Identity> identity(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.identity(key));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @GetMapping("/api/devflow/open/capability") ResponseEntity<Capability> capability(JwtAuthenticationToken authentication) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Capability(true,destinations.origin()));
    }
    record Query(String tenant, String project, UUID workItemId) { }
    record CreateQuery(String tenant,String project,UUID id,String title,String type) { }
    record RequirementCreateQuery(String tenant,String project,UUID id,String title,String description) { @Override public String toString(){return "RequirementCreateQuery[redacted]";} }
    record CreatedRequirement(UUID id,String title,long version) { }
    record DiscussionQuery(String tenant,String project,DevFlowApiKeyLookup.DiscussionConfirm confirmation) { @Override public String toString(){return "DiscussionQuery[redacted]";} }
    record PublicationQuery(String tenant,String project,DevFlowApiKeyLookup.DiscussionPublication publication) { @Override public String toString(){return "PublicationQuery[redacted]";} }
    record SearchQuery(String tenant,String project,String query,UUID before) { }
    record RequirementQuery(String tenant,String project,String query,String after) { }
    record CaseQuery(String tenant,String project,String query,UUID after) { }
    record Item(UUID id, String title, String type) { }
    record DirectoryQuery(String tenant,String after) { }
    record InvitedQuery(String tenant,DevFlowApiKeyLookup.InvitationCursor after) { }
    @PostMapping("/api/devflow/open/invited-projects") ResponseEntity<DevFlowApiKeyLookup.InvitedChoices> invited(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody InvitedQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.invited(key,query.tenant(),query.after()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/tenants") ResponseEntity<DevFlowApiKeyLookup.Choices> tenants(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody DirectoryQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.tenants(key,query.after()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/projects") ResponseEntity<DevFlowApiKeyLookup.Choices> projects(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody DirectoryQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.projects(key,query.tenant(),query.after()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/requirements/search")
    ResponseEntity<DevFlowApiKeyLookup.RequirementResult> searchRequirements(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody RequirementQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(query==null)return failure(HttpStatus.BAD_REQUEST);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.searchRequirements(key,query.tenant(),query.project(),query.query(),query.after()));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){
            if(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404)return failure(HttpStatus.FAILED_DEPENDENCY);
            return failure(HttpStatus.BAD_GATEWAY);
        } catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/test-cases/search")
    ResponseEntity<DevFlowApiKeyLookup.RequirementResult> searchTestCases(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody CaseQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.searchTestCases(key,query.tenant(),query.project(),query.query(),query.after()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/work-items/search")
    ResponseEntity<DevFlowApiKeyLookup.SearchResult> search(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody SearchQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(query==null)return failure(HttpStatus.BAD_REQUEST);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.search(key,query.tenant(),query.project(),query.query(),query.before()));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){
            if(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404)return failure(HttpStatus.FAILED_DEPENDENCY);
            return failure(HttpStatus.BAD_GATEWAY);
        } catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/discussions/confirm")
    ResponseEntity<DevFlowApiKeyLookup.DiscussionReceipt> confirmDiscussion(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody DiscussionQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(lookup.confirmDiscussion(key,query.tenant(),query.project(),query.confirmation()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){int status=denied.getStatusCode().value();if(status==409)return failure(HttpStatus.CONFLICT);if(status==401 || status==403 || status==404)return failure(HttpStatus.FAILED_DEPENDENCY);return failure(HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/discussions/publish")
    ResponseEntity<Void> publishDiscussion(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody PublicationQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);lookup.publishDiscussion(key,query.tenant(),query.project(),query.publication());return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){int status=denied.getStatusCode().value();if(status==401 || status==403 || status==404)return failure(HttpStatus.FAILED_DEPENDENCY);return failure(HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/requirements/create")
    ResponseEntity<CreatedRequirement> createRequirement(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody RequirementCreateQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);var item=lookup.createRequirement(key,query.tenant(),query.project(),query.id(),query.title(),query.description());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new CreatedRequirement(item.id(),item.title(),item.version()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){int status=denied.getStatusCode().value();if(status==409)return failure(HttpStatus.CONFLICT);if(status==401 || status==403 || status==404)return failure(HttpStatus.FAILED_DEPENDENCY);return failure(HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/work-items/create")
    ResponseEntity<Item> create(JwtAuthenticationToken authentication,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody CreateQuery query) {
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(query==null)return failure(HttpStatus.BAD_REQUEST);var item=lookup.create(key,query.tenant(),query.project(),query.id(),query.title(),query.type());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Item(item.id().value(),item.title(),item.type()));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){int status=denied.getStatusCode().value();if(status==409)return failure(HttpStatus.CONFLICT);if(status==401 || status==403 || status==404)return failure(HttpStatus.FAILED_DEPENDENCY);return failure(HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/api/devflow/open/work-items/lookup")
    ResponseEntity<Item> find(JwtAuthenticationToken authentication, @RequestHeader("X-DevFlow-Api-Key") String key, @RequestBody Query query) {
        if (EmployeeIdentity.fromAuthentication(authentication).isEmpty()) return failure(HttpStatus.FORBIDDEN);
        try {
            if (query == null) return failure(HttpStatus.BAD_REQUEST);
            var item = lookup.workItem(key, query.tenant(), query.project(), query.workItemId());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Item(item.id().value(), item.title(), item.type()));
        } catch (IllegalArgumentException invalid) { return failure(HttpStatus.BAD_REQUEST); }
        catch (HttpClientErrorException denied) {
            if (denied.getStatusCode().value() == 401 || denied.getStatusCode().value() == 403 || denied.getStatusCode().value() == 404)
                return failure(HttpStatus.FAILED_DEPENDENCY);
            return failure(HttpStatus.BAD_GATEWAY);
        } catch (RestClientException | IllegalStateException unavailable) { return failure(HttpStatus.BAD_GATEWAY); }
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status) { return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build(); }
}
