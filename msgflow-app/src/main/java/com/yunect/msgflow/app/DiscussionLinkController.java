package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionLinkConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Requires an independently authorized DevFlow user context and a current message membership. */
@RestController
@RequestMapping("/api/work-items/{projectId}/{itemId}/discussion-source")
@ConditionalOnProperty(prefix="msgflow.modules.workflow.links",name="enabled",havingValue="true")
final class DiscussionLinkController {
    private final DiscussionLinks links;
    DiscussionLinkController(DiscussionLinks links) {this.links=links;}
    record Input(String conversationId,List<String> messageIds) { }

    @PostMapping
    ResponseEntity<Void> link(JwtAuthenticationToken authentication,@PathVariable String projectId,@PathVariable String itemId,@RequestBody Input input) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if(input==null||input.messageIds()==null||input.messageIds().stream().anyMatch(java.util.Objects::isNull))throw new IllegalArgumentException("Invalid selection");
            var item=workItem(projectId,itemId);var source=new DiscussionLinks.Source(input.conversationId(),input.messageIds());
            return links.link(actor.get(),item,source)?ResponseEntity.ok().cacheControl(CacheControl.noStore()).build():ResponseEntity.notFound().build();
        } catch(DiscussionLinkConflictException conflict) {return ResponseEntity.status(HttpStatus.CONFLICT).build();}
        catch(IllegalArgumentException invalid) {return ResponseEntity.badRequest().build();}
        catch(IllegalStateException unavailable) {return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }
    @GetMapping
    ResponseEntity<DiscussionLinks.Source> source(JwtAuthenticationToken authentication,@PathVariable String projectId,@PathVariable String itemId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            return links.source(actor.get(),workItem(projectId,itemId))
                .map(source->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(source))
                .orElseGet(()->ResponseEntity.notFound().build());
        } catch(IllegalArgumentException invalid) {return ResponseEntity.badRequest().build();}
        catch(IllegalStateException unavailable) {return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }
    private static DiscussionLinks.WorkItem workItem(String projectId,String itemId) {
        var id=UUID.fromString(itemId);
        if(!id.toString().equalsIgnoreCase(itemId))throw new IllegalArgumentException("Invalid work item");
        return new DiscussionLinks.WorkItem(projectId,id);
    }
}
