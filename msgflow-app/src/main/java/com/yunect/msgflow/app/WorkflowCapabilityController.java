package com.yunect.msgflow.app;

import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Reports whether the optional work collaboration module is enabled. */
@RestController
final class WorkflowCapabilityController {
    private final MsgFlowApplication.AssemblyStatus assembly;
    WorkflowCapabilityController(MsgFlowApplication.AssemblyStatus assembly){this.assembly=assembly;}
    @GetMapping("/api/workflow/capability")
    ResponseEntity<Map<String,Boolean>> capability(JwtAuthenticationToken authentication){
        if(EmployeeIdentity.fromAuthentication(authentication).isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("available",assembly.enabledModules().contains("workflow")));
    }
}
