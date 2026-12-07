package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Project choices are derived from the employee's current DevFlow permissions. */
@RestController
@ConditionalOnExpression("('${msgflow.modules.workflow.creation.enabled:false}' == 'true' || '${msgflow.modules.workflow.handoff.enabled:false}' == 'true') && '${msgflow.devflow.authorization.enabled:false}' == 'true'")
final class DiscussionProjectController {
    private final DevFlowWorkItemAuthorization gateway;
    DiscussionProjectController(DevFlowWorkItemAuthorization gateway){this.gateway=gateway;}
    @GetMapping("/api/discussion-projects")
    ResponseEntity<DevFlowWorkItemAuthorization.ProjectChoices> list(JwtAuthenticationToken authentication,@RequestParam(required=false) String after) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
        try {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(gateway.creatableProjects(actor.get(),after));}
        catch(WorkItemCreationDeniedException denied){return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();}
        catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build();}
        catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();}
    }
}
