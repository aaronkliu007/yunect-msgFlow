package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountDirectory;
import com.yunect.msgflow.identity.api.AccountManagement;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 只返回账号管理者所需资料；不返回凭据。 */
@RestController
@RequestMapping("/api/accounts")
@ConditionalOnProperty(prefix="msgflow.accounts",name="enabled",havingValue="true")
final class AccountDirectoryController {
    private final AccountDirectory accounts;
    AccountDirectoryController(AccountDirectory accounts){this.accounts=accounts;}
    @GetMapping("/capability") ResponseEntity<Map<String,Boolean>> capability(HttpServletRequest request,JwtAuthenticationToken authentication) {
        var actor=actor(request,authentication);if(actor==null)return failure(HttpStatus.FORBIDDEN);
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("manage",accounts.canManage(actor)));}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/by-subject") ResponseEntity<AccountDirectory.Account> find(HttpServletRequest request,JwtAuthenticationToken authentication,@RequestParam String subjectId) {
        var actor=actor(request,authentication);if(actor==null)return failure(HttpStatus.FORBIDDEN);
        try{return accounts.findBySubject(actor,subjectId).map(a->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(a)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private AccountManagement.Actor actor(HttpServletRequest request,JwtAuthenticationToken authentication) {
        if(!request.isSecure())return null;
        return EmployeeIdentity.fromAuthentication(authentication).map(a->new AccountManagement.Actor(a.issuer(),a.tenantId(),a.subjectId())).orElse(null);
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
