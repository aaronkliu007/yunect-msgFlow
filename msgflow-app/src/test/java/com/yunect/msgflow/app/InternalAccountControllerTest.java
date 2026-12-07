package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.yunect.foundation.security.RateLimitDecision;
import org.yunect.foundation.security.RateLimitPolicy;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class InternalAccountControllerTest {
    final AccountAuthentication accounts=mock(AccountAuthentication.class);
    final AccountSessionState states=mock(AccountSessionState.class);
    final RateLimitPolicy limits=mock(RateLimitPolicy.class);
    final HttpServletRequest request=mock(HttpServletRequest.class);
    final InternalAccountController controller=new InternalAccountController(accounts,states,limits,"identity-service");
    JwtAuthenticationToken token(String client,String subject,String tenant,boolean sid,boolean scope) {
        var builder=Jwt.withTokenValue("token").header("alg","RS256").subject(subject).claim("client_id",client).claim("tenant_id",tenant);
        if(sid)builder.claim("sid","employee-session");
        return new JwtAuthenticationToken(builder.build(),scope?List.of(new SimpleGrantedAuthority("SCOPE_msgflow.account.verify")):List.of());
    }
    @Test void requiresSecureDedicatedMachineAndTenantAndWipesPassword() {
        when(request.isSecure()).thenReturn(true);
        when(limits.check(any(),any())).thenReturn(new RateLimitDecision(true,1,Instant.now()));
        when(accounts.authenticate(eq("tenant"),eq("alice"),any())).thenReturn(Optional.of(new AccountAuthentication.AuthenticatedAccount("tenant","subject",3)));
        var password="valid-password".toCharArray();
        var input=new InternalAccountController.LoginInput("tenant","alice",password);
        var ok=controller.authenticate(request,token("identity-service","identity-service","tenant",false,true),input);
        assertEquals(200,ok.getStatusCode().value()); assertEquals(3,ok.getBody().credentialVersion());
        for(char c:password)assertEquals('\0',c);
        for(var bad:List.of(token("other","other","tenant",false,true),token("identity-service","employee","tenant",false,true),
                token("identity-service","identity-service","tenant",true,true),token("identity-service","identity-service","tenant",false,false),
                token("identity-service","identity-service","other",false,true))) {
            var secret="valid-password".toCharArray();
            assertEquals(403,controller.authenticate(request,bad,new InternalAccountController.LoginInput("tenant","alice",secret)).getStatusCode().value());
            for(char c:secret)assertEquals('\0',c);
        }
        when(request.isSecure()).thenReturn(false);
        assertEquals(403,controller.authenticate(request,token("identity-service","identity-service","tenant",false,true),new InternalAccountController.LoginInput("tenant","alice","password".toCharArray())).getStatusCode().value());
        verify(accounts,times(1)).authenticate(anyString(),anyString(),any());
    }
    @Test void rejectsBadCredentialsLimitsAndStorageFailuresWithoutDisclosure() {
        when(request.isSecure()).thenReturn(true); var token=token("identity-service","identity-service","tenant",false,true);
        when(limits.check(any(),any())).thenReturn(new RateLimitDecision(false,0,Instant.now()),new RateLimitDecision(true,1,Instant.now()),new RateLimitDecision(true,1,Instant.now()));
        assertEquals(429,controller.authenticate(request,token,new InternalAccountController.LoginInput("tenant","alice","password".toCharArray())).getStatusCode().value());
        when(accounts.authenticate(anyString(),anyString(),any())).thenReturn(Optional.empty()).thenThrow(new IllegalStateException("sensitive"));
        assertEquals(422,controller.authenticate(request,token,new InternalAccountController.LoginInput("tenant","alice","password".toCharArray())).getStatusCode().value());
        var failure=controller.authenticate(request,token,new InternalAccountController.LoginInput("tenant","alice","password".toCharArray()));
        assertEquals(503,failure.getStatusCode().value()); assertNull(failure.getBody()); assertTrue(failure.getHeaders().getCacheControl().contains("no-store"));
    }
    @Test void sessionStateIsBoundToTokenTenant() {
        when(request.isSecure()).thenReturn(true); when(limits.check(any(),any())).thenReturn(new RateLimitDecision(true,1,Instant.now()));
        when(states.find("tenant","subject")).thenReturn(Optional.of(new AccountSessionState.State(false,4)));
        var token=token("identity-service","identity-service","tenant",false,true);
        var result=controller.state(request,token,new InternalAccountController.StateInput("tenant","subject"));
        assertEquals(200,result.getStatusCode().value()); assertFalse(result.getBody().enabled()); assertEquals(4,result.getBody().credentialVersion());
        assertEquals(403,controller.state(request,token,new InternalAccountController.StateInput("other","subject")).getStatusCode().value());
    }
}
