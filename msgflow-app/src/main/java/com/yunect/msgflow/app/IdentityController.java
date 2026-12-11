package com.yunect.msgflow.app;

import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Projects an already verified Identity employee token; it grants no conversation access. */
@RestController
final class IdentityController {
    @GetMapping("/api/identity/me")
    ResponseEntity<EmployeeIdentity> current(JwtAuthenticationToken authentication) {
        var actor = com.yunect.msgflow.app.EmployeeIdentity.fromAuthentication(authentication);
        return actor.map(value -> ResponseEntity.ok(new EmployeeIdentity(value.subjectId(), value.tenantId(), value.issuer())))
                .orElseGet(() -> ResponseEntity.status(403).build());
    }

    record EmployeeIdentity(String subjectId, String tenantId, String issuer) { }
}
