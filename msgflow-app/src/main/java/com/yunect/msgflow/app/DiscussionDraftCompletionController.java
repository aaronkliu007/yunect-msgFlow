package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.*;
import java.util.Objects;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Only an authenticated DevFlow receipt can provide the item and its source identifiers. */
@RestController
@RequestMapping("/api/discussion-draft-handoffs")
@ConditionalOnProperty(prefix="msgflow.modules.workflow.handoff",name="enabled",havingValue="true")
final class DiscussionDraftCompletionController {
    private final DevFlowWorkItemAuthorization gateway;
    private final DiscussionLinks links;
    DiscussionDraftCompletionController(DevFlowWorkItemAuthorization gateway,DiscussionLinks links){this.gateway=Objects.requireNonNull(gateway);this.links=Objects.requireNonNull(links);}
    record Input(String projectId) { }
    record Result(String projectId,UUID workItemId) { }
    @PostMapping("/{draftId}/complete") ResponseEntity<Result> complete(JwtAuthenticationToken auth,@PathVariable UUID draftId,@RequestBody Input input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null||input.projectId()==null)throw new IllegalArgumentException("Invalid project");
            var completion=gateway.completedDraft(actor.get(),input.projectId(),draftId);
            if(completion.isEmpty())return failure(HttpStatus.NOT_FOUND);
            var receipt=completion.get();var item=new DiscussionLinks.WorkItem(input.projectId(),receipt.workItemId());
            var source=new DiscussionLinks.Source(receipt.conversationId(),receipt.messageIds());
            if(!links.link(actor.get(),item,source))return failure(HttpStatus.NOT_FOUND);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(input.projectId(),receipt.workItemId()));
        } catch(WorkItemCreationDeniedException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(DiscussionLinkConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
