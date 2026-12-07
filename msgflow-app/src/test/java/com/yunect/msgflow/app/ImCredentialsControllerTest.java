package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.im.api.ImUserCredentials;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImCredentialsControllerTest {
    @Test void usesOnlyAuthenticatedEmployeeAndDisablesCredentialCaching() {
        var service=mock(ImUserCredentials.class);var controller=new ImCredentialsController(service);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice")
            .audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var actor=new ChatIdentity("https://id.test","tenant","alice");var auth=new JwtAuthenticationToken(jwt,List.of());
        when(service.issue(actor)).thenReturn(new ImUserCredentials.Credential("org#app","m123","secret-token",Instant.parse("2026-12-02T00:10:00Z")));
        var result=controller.issue(auth);assertEquals(HttpStatus.OK,result.getStatusCode());assertEquals("m123",result.getBody().userId());
        assertTrue(result.getHeaders().getCacheControl().contains("no-store"));assertEquals(HttpStatus.FORBIDDEN,controller.issue(null).getStatusCode());
        verify(service,times(1)).issue(actor);
        when(service.issue(actor)).thenThrow(new IllegalStateException("private provider error"));
        var failure=controller.issue(auth);assertEquals(HttpStatus.SERVICE_UNAVAILABLE,failure.getStatusCode());assertNull(failure.getBody());
    }
}
