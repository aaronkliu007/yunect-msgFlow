package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.yunect.foundation.security.RateLimitKey;
import org.yunect.foundation.security.RateLimitPolicy;
import org.yunect.foundation.web.RequestMetadata;

/** 只接受 Foundation 已验签和在线验证的专用机器令牌。 */
@RestController
@RequestMapping("/internal/identity/accounts")
@ConditionalOnProperty(prefix="msgflow.accounts.internal",name="enabled",havingValue="true")
final class InternalAccountController {
    private static final String SCOPE="SCOPE_msgflow.account.verify";
    private final AccountAuthentication accounts;
    private final AccountSessionState states;
    private final RateLimitPolicy limits;
    private final String client;
    InternalAccountController(AccountAuthentication accounts, AccountSessionState states,
            @Qualifier("identityLoginRateLimit") RateLimitPolicy limits,
            @Value("${msgflow.accounts.internal.client-id}") String client) {
        if (client==null||!client.matches("[A-Za-z0-9._~-]{1,255}")) throw new IllegalArgumentException("Invalid identity client");
        this.accounts=accounts; this.states=states; this.limits=limits; this.client=client;
    }
    record LoginInput(String tenantId,String loginName,char[] password) {
        @Override public String toString() { return "LoginInput[redacted]"; }
    }
    record StateInput(String tenantId,String subjectId) { }
    record LoginResult(String tenantId,String subjectId,long credentialVersion) { }
    @PostMapping("/authenticate")
    ResponseEntity<LoginResult> authenticate(HttpServletRequest request,JwtAuthenticationToken token,@RequestBody LoginInput input) {
        try {
            String tenant=input==null?null:input.tenantId();
            if(!allowed(request,token,tenant))return failure(HttpStatus.FORBIDDEN);
            if(!valid(input.loginName(),255)||input.password()==null||input.password().length==0||input.password().length>512)return failure(HttpStatus.BAD_REQUEST);
            if(!admitted(tenant))return failure(HttpStatus.TOO_MANY_REQUESTS);
            var account=accounts.authenticate(tenant,input.loginName(),input.password());
            if(account.isEmpty())return failure(HttpStatus.UNPROCESSABLE_CONTENT);
            var found=account.get();
            if(!tenant.equals(found.tenantId())||!valid(found.subjectId(),255)||found.credentialVersion()<0)throw new IllegalStateException();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new LoginResult(tenant,found.subjectId(),found.credentialVersion()));
        } catch(RuntimeException unavailable) {return failure(HttpStatus.SERVICE_UNAVAILABLE);}
        finally {if(input!=null&&input.password()!=null)Arrays.fill(input.password(),'\0');}
    }
    @PostMapping("/state")
    ResponseEntity<AccountSessionState.State> state(HttpServletRequest request,JwtAuthenticationToken token,@RequestBody StateInput input) {
        try {
            String tenant=input==null?null:input.tenantId();
            if(!allowed(request,token,tenant))return failure(HttpStatus.FORBIDDEN);
            if(!valid(input.subjectId(),255))return failure(HttpStatus.BAD_REQUEST);
            if(!admitted(tenant))return failure(HttpStatus.TOO_MANY_REQUESTS);
            var state=states.find(tenant,input.subjectId());
            return state.isPresent()?ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(state.get()):failure(HttpStatus.NOT_FOUND);
        } catch(RuntimeException unavailable) {return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private boolean allowed(HttpServletRequest request,JwtAuthenticationToken token,String tenant) {
        if(request==null||!request.isSecure()||token==null||!token.isAuthenticated()||!valid(tenant,128))return false;
        var claims=token.getToken().getClaims();
        return client.equals(claims.get("client_id"))&&client.equals(token.getToken().getSubject())
                &&tenant.equals(claims.get("tenant_id"))&&!claims.containsKey("sid")
                &&token.getAuthorities().stream().anyMatch(authority->SCOPE.equals(authority.getAuthority()));
    }
    private boolean admitted(String tenant) {
        String id=UUID.randomUUID().toString();
        return limits.check(new RateLimitKey("identity-account",client+":"+tenant),new RequestMetadata(id,id)).allowed();
    }
    private static boolean valid(String value,int max) {
        return value!=null&&!value.isBlank()&&value.length()<=max&&!value.chars().anyMatch(Character::isISOControl);
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status) {return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
