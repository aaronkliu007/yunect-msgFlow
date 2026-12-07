package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.yunect.foundation.oidc.OidcPrincipal;

/** Called only with a token already verified and checked by the resource server. */
final class EmployeeIdentity {
    private EmployeeIdentity() { }
    static Optional<ChatIdentity> fromAuthentication(JwtAuthenticationToken authentication) {
        if (authentication == null || !authentication.isAuthenticated()) return Optional.empty();
        var token = authentication.getToken();
        Object sid = token.getClaims().get("sid");
        if (!(sid instanceof String value) || value.isBlank() || value.length() > 256 || value.chars().anyMatch(Character::isISOControl)) {
            return Optional.empty();
        }
        try {
            var principal = OidcPrincipal.fromJwt(token);
            if (principal.tenantId() == null) return Optional.empty();
            return Optional.of(new ChatIdentity(principal.issuer().toASCIIString(), principal.tenantId(), principal.subjectId()));
        } catch (IllegalArgumentException ex) {
            return Optional.empty();
        }
    }
}
