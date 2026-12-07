package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(prefix="msgflow.modules.workflow.cards",name="enabled",havingValue="true")
final class WorkItemCardController {
    private final WorkItemCards cards;
    private final DraftHandoffLink destinations;
    WorkItemCardController(WorkItemCards cards,DraftHandoffLink destinations) { this.cards=cards; this.destinations=destinations; }
    record View(boolean restricted,String title,String type,String url) { }
    @PostMapping("/api/work-items/{projectId}/{itemId}/discussion-card")
    ResponseEntity<WorkItemCards.Publication> publish(JwtAuthenticationToken authentication,@PathVariable String projectId,@PathVariable String itemId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            var id=UUID.fromString(itemId);if(!id.toString().equalsIgnoreCase(itemId))throw new IllegalArgumentException("Invalid work item");
            return cards.publish(actor.get(),new DiscussionLinks.WorkItem(projectId,id))
                .map(result->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result)).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/api/conversations/{conversationId}/messages/{messageId}/work-item-card")
    ResponseEntity<View> read(JwtAuthenticationToken authentication,@PathVariable String conversationId,@PathVariable String messageId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            return cards.read(actor.get(),conversationId,messageId)
                .map(result->{var view=result.restricted()?new View(true,null,null,null):new View(false,result.details().title(),result.details().type(),destinations.workItemUrl(actor.get().tenantId(),result.item().projectId(),result.item().workItemId()));
                    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);}).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
