package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.yunect.foundation.security.InMemoryFixedWindowRateLimitPolicy;
import org.yunect.foundation.security.RateLimitKey;
import org.yunect.foundation.web.RequestMetadata;

@RestController
final class LocalLoginController {
    private final AccountAuthentication accounts; private final AccountSessionState states; private final String tenant;
    private final InMemoryFixedWindowRateLimitPolicy limits=new InMemoryFixedWindowRateLimitPolicy(30,java.time.Duration.ofMinutes(1),java.time.Clock.systemUTC());
    LocalLoginController(AccountAuthentication accounts,AccountSessionState states,@Value("${msgflow.accounts.tenant-id:default}") String tenant){this.accounts=accounts;this.states=states;this.tenant=tenant;}
    record LoginInput(String username,char[] password) { @Override public String toString(){return "LoginInput[redacted]";} }
    @GetMapping("/api/csrf") ResponseEntity<Void> csrf(CsrfToken token){token.getToken();return ResponseEntity.noContent().build();}
    @PostMapping("/api/local-login") ResponseEntity<Void> login(@RequestBody LoginInput input,HttpServletRequest request,HttpServletResponse response){
        response.setHeader("Cache-Control","no-store");
        try {
            if(input==null||input.username()==null||input.username().isBlank()||input.username().length()>255||input.username().chars().anyMatch(Character::isISOControl)||input.password()==null||input.password().length==0||input.password().length>512) return ResponseEntity.badRequest().build();
            String id=UUID.randomUUID().toString();
            if(!limits.check(new RateLimitKey("local-login",request.getRemoteAddr()),new RequestMetadata(id,id)).allowed()) return ResponseEntity.status(429).build();
            var result=accounts.authenticate(tenant,input.username(),input.password());
            if(result.isEmpty())return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            var account=result.get();
            if(!tenant.equals(account.tenantId())||account.subjectId()==null||account.subjectId().isBlank()||account.credentialVersion()<0||states.find(tenant,account.subjectId()).filter(s->s.enabled()&&s.credentialVersion()==account.credentialVersion()).isEmpty())return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
            Instant now=Instant.now();
            var principal=new LocalPrincipal(tenant,account.subjectId(),account.credentialVersion(),now.plusSeconds(28800),UUID.randomUUID().toString());
            var context=SecurityContextHolder.createEmptyContext();
            context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(principal,null,List.of()));
            request.getSession(true);request.changeSessionId();SecurityContextHolder.setContext(context);
            new HttpSessionSecurityContextRepository().saveContext(context,request,response);
            return ResponseEntity.noContent().build();
        } catch(RuntimeException failure){return ResponseEntity.status(503).build();}
        finally {if(input!=null&&input.password()!=null)Arrays.fill(input.password(),'\0');}
    }
}
