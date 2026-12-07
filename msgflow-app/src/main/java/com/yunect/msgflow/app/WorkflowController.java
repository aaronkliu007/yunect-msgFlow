package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionDrafts;
import com.yunect.msgflow.workflow.api.SelectionUnavailableException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations/{conversationId}/work-item-drafts")
@ConditionalOnProperty(prefix = "msgflow.modules.workflow", name = "enabled", havingValue = "true")
final class WorkflowController {
    private final DiscussionDrafts drafts;
    WorkflowController(DiscussionDrafts drafts) { this.drafts = drafts; }
    record Input(List<String> messageIds) { }

    @PostMapping
    ResponseEntity<DiscussionDrafts.Draft> prepare(JwtAuthenticationToken authentication,
            @PathVariable String conversationId, @RequestBody Input input) {
        var actor = EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if (input == null) throw new IllegalArgumentException("Invalid input");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(drafts.prepare(actor.get(), conversationId, input.messageIds()));
        } catch (SelectionUnavailableException unavailable) { return ResponseEntity.notFound().build(); }
        catch (IllegalArgumentException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }
}
