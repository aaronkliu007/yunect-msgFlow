package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** 目标产品来源来自部署配置，不接收浏览器传入的地址。 */
@RestController
@RequestMapping("/api/external-work-items/{tenantId}/{projectId}/{itemId}/discussion-source")
@ConditionalOnProperty(prefix="msgflow.modules.workflow.external-links",name="enabled",havingValue="true")
final class ExternalDiscussionLinkController {
    private final ExternalDiscussionLinks links;private final String origin;
    ExternalDiscussionLinkController(ExternalDiscussionLinks links,@Value("${msgflow.devflow.web-origin}") String origin){
        this.links=java.util.Objects.requireNonNull(links);var parsed=URI.create(origin);
        if(!"https".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null||parsed.getRawUserInfo()!=null||parsed.getRawQuery()!=null||parsed.getRawFragment()!=null||!(parsed.getRawPath()==null||parsed.getRawPath().isEmpty())||parsed.getPort()==0||parsed.getPort()>65535)throw new IllegalArgumentException("Invalid DevFlow origin");
        this.origin=origin;
    }
    record Input(String conversationId,List<String> messageIds) { }
    @PostMapping ResponseEntity<Void> link(JwtAuthenticationToken auth,@PathVariable String tenantId,@PathVariable String projectId,@PathVariable String itemId,@RequestBody Input input){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null||input.messageIds()==null||input.messageIds().stream().anyMatch(java.util.Objects::isNull))throw new IllegalArgumentException("Invalid selection");
            return links.link(actor.get(),item(tenantId,projectId,itemId),new DiscussionLinks.Source(input.conversationId(),input.messageIds()))?ResponseEntity.ok().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);
        }catch(DiscussionLinkConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping ResponseEntity<DiscussionLinks.Source> source(JwtAuthenticationToken auth,@PathVariable String tenantId,@PathVariable String projectId,@PathVariable String itemId){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return links.source(actor.get(),item(tenantId,projectId,itemId)).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private ExternalDiscussionLinks.WorkItem item(String tenant,String project,String rawId){var id=UUID.fromString(rawId);if(!id.toString().equalsIgnoreCase(rawId))throw new IllegalArgumentException("Invalid item");return new ExternalDiscussionLinks.WorkItem(origin,tenant,project,id);}
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
