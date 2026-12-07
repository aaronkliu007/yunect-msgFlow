package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionWorkItems;
import com.yunect.msgflow.workflow.api.SelectionUnavailableException;
import com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Requires an explicit user action and independent authorization on both sides. */
@RestController
@RequestMapping("/api/discussion-work-items")
@ConditionalOnProperty(prefix="msgflow.modules.workflow.creation",name="enabled",havingValue="true")
final class DiscussionWorkItemController {
    private final DiscussionWorkItems workItems;
    DiscussionWorkItemController(DiscussionWorkItems workItems){this.workItems=workItems;}
    record Input(UUID operationId,String projectId,String title,String type,String conversationId,List<String> messageIds) { }
    @PostMapping ResponseEntity<DiscussionWorkItems.Result> create(JwtAuthenticationToken authentication,@RequestBody Input input){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if(input==null||input.messageIds()==null||input.messageIds().stream().anyMatch(java.util.Objects::isNull))throw new IllegalArgumentException("Invalid input");
            var command=new DiscussionWorkItems.Command(input.operationId(),input.projectId(),input.title(),input.type(),input.conversationId(),input.messageIds());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workItems.create(actor.get(),command));
        } catch(SelectionUnavailableException unavailable){return ResponseEntity.notFound().build();}
        catch(WorkItemCreationDeniedException denied){return ResponseEntity.status(HttpStatus.FORBIDDEN).build();}
        catch(com.yunect.msgflow.workflow.api.DiscussionCreationConflictException|com.yunect.msgflow.workflow.api.DiscussionLinkConflictException conflict){return ResponseEntity.status(HttpStatus.CONFLICT).build();}
        catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}
        catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }
    @PostMapping("/{operationId}/retry-link") ResponseEntity<DiscussionWorkItems.Result> retryLink(
            JwtAuthenticationToken authentication,@PathVariable UUID operationId){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(workItems.retryLink(actor.get(),operationId));}
        catch(SelectionUnavailableException unavailable){return ResponseEntity.notFound().build();}
        catch(com.yunect.msgflow.workflow.api.DiscussionLinkConflictException conflict){return ResponseEntity.status(HttpStatus.CONFLICT).build();}
        catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }

}
