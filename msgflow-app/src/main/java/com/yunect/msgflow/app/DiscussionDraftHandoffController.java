package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** Explicit employee action; source visibility is rechecked before DevFlow receives content. */
@RestController
@RequestMapping("/api/discussion-draft-handoffs")
@ConditionalOnProperty(prefix="msgflow.modules.workflow.handoff",name="enabled",havingValue="true")
final class DiscussionDraftHandoffController {
    private final DiscussionDrafts drafts;
    private final DevFlowWorkItemAuthorization gateway;
    private final DraftHandoffLink links;
    DiscussionDraftHandoffController(DiscussionDrafts drafts,DevFlowWorkItemAuthorization gateway,DraftHandoffLink links){this.drafts=Objects.requireNonNull(drafts);this.gateway=Objects.requireNonNull(gateway);this.links=Objects.requireNonNull(links);}
    record Input(UUID draftId,String projectId,String conversationId,List<String> messageIds,String text) { }
    record Receipt(UUID draftId,String projectId,String url) { }
    @GetMapping("/{draftId}") ResponseEntity<Receipt> recover(JwtAuthenticationToken auth,@PathVariable UUID draftId,@RequestParam String projectId) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            var url=links.url(actor.get().tenantId(),projectId,draftId);
            var completed=gateway.completedDraft(actor.get(),projectId,draftId);
            var stored=completed.map(value->new DevFlowWorkItemAuthorization.StoredDraft(value.conversationId(),value.messageIds()));
            if(stored.isEmpty())stored=gateway.findDraft(actor.get(),projectId,draftId);
            if(stored.isEmpty())return failure(HttpStatus.NOT_FOUND);
            var source=stored.get();var checked=drafts.prepare(actor.get(),source.conversationId(),source.messageIds());
            if(checked==null||!source.conversationId().equals(checked.conversationId())||checked.sources()==null||checked.sources().size()!=source.messageIds().size())throw new IllegalStateException("Invalid source");
            for(int i=0;i<source.messageIds().size();i++)if(checked.sources().get(i)==null||!source.messageIds().get(i).equals(checked.sources().get(i).messageId()))throw new IllegalStateException("Invalid source");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Receipt(draftId,projectId,url));
        } catch(SelectionUnavailableException unavailable){return failure(HttpStatus.NOT_FOUND);}
        catch(WorkItemCreationDeniedException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping ResponseEntity<Receipt> handoff(JwtAuthenticationToken auth,@RequestBody Input input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null||input.draftId()==null||input.projectId()==null||input.conversationId()==null||input.text()==null||input.text().length()>16384
                ||input.text().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>65532||input.messageIds()==null||input.messageIds().isEmpty()||input.messageIds().size()>20
                ||input.messageIds().stream().anyMatch(Objects::isNull)||new HashSet<>(input.messageIds()).size()!=input.messageIds().size())throw new IllegalArgumentException("Invalid draft");
            var url=links.url(actor.get().tenantId(),input.projectId(),input.draftId());
            var ids=List.copyOf(input.messageIds());var source=drafts.prepare(actor.get(),input.conversationId(),ids);
            if(source==null||!input.conversationId().equals(source.conversationId())||source.sources()==null||source.sources().size()!=ids.size())throw new IllegalStateException("Invalid source");
            for(int i=0;i<ids.size();i++)if(source.sources().get(i)==null||!ids.get(i).equals(source.sources().get(i).messageId())||source.sources().get(i).preview()==null)throw new IllegalStateException("Invalid source");
            gateway.sendDraft(actor.get(),input.draftId(),input.projectId(),input.text(),input.conversationId(),ids);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Receipt(input.draftId(),input.projectId(),url));
        } catch(SelectionUnavailableException unavailable){return failure(HttpStatus.NOT_FOUND);}
        catch(WorkItemCreationDeniedException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(DiscussionCreationConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
