package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

/** Both products recheck the caller's access for every operation. */
@RestController
@RequestMapping("/api/devflow/open/requirements/discussion-source")
@ConditionalOnExpression("'${msgflow.devflow.apikey.enabled:false}' == 'true' && '${msgflow.modules.workflow.enabled:false}' == 'true' && '${msgflow.modules.workflow.object-links.enabled:false}' == 'true'")
final class DevFlowRequirementDiscussionController {
    private final DevFlowApiKeyLookup lookup;private final ExternalObjectDiscussionLinks links;private final String origin;
    DevFlowRequirementDiscussionController(DevFlowApiKeyLookup lookup,ExternalObjectDiscussionLinks links,@Value("${msgflow.devflow.web-origin}") String origin){this.lookup=Objects.requireNonNull(lookup);this.links=Objects.requireNonNull(links);this.origin=new DraftHandoffLink(origin).origin();}
    record Query(String tenant,String project,UUID requirementId) { }
    record Link(String tenant,String project,UUID requirementId,String conversationId,List<String> messageIds) { }
    @GetMapping("/capability") ResponseEntity<java.util.Map<String,Boolean>> capability(JwtAuthenticationToken auth) {
        if(EmployeeIdentity.fromAuthentication(auth).isEmpty())return failure(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(java.util.Map.of("available",true));
    }
    @PostMapping("/link") ResponseEntity<Void> link(JwtAuthenticationToken auth,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody Link input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null || input.messageIds()==null || input.messageIds().stream().anyMatch(Objects::isNull))throw new IllegalArgumentException("Invalid request");
            lookup.authorizeRequirementLink(key,input.tenant(),input.project(),input.requirementId());
            var target=target(input.tenant(),input.project(),input.requirementId());
            return links.link(actor.get(),target,new Source(input.conversationId(),input.messageIds()))?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);
        } catch(DiscussionLinkConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    @PostMapping("/read") ResponseEntity<Source> read(JwtAuthenticationToken auth,@RequestHeader("X-DevFlow-Api-Key") String key,@RequestBody Query input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null)throw new IllegalArgumentException("Invalid request");
            lookup.authorizeRequirementRead(key,input.tenant(),input.project(),input.requirementId());
            var source=links.source(actor.get(),target(input.tenant(),input.project(),input.requirementId()));
            lookup.authorizeRequirementRead(key,input.tenant(),input.project(),input.requirementId());
            return source.map(s->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(s)).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(HttpClientErrorException denied){return failure(denied.getStatusCode().value()==401 || denied.getStatusCode().value()==403 || denied.getStatusCode().value()==404?HttpStatus.FAILED_DEPENDENCY:HttpStatus.BAD_GATEWAY);}
        catch(RestClientException | IllegalStateException unavailable){return failure(HttpStatus.BAD_GATEWAY);}
    }
    private ExternalObjectDiscussionLinks.Target target(String tenant,String project,UUID id){return new ExternalObjectDiscussionLinks.Target(origin,tenant,project,"REQUIREMENT",id);}
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
