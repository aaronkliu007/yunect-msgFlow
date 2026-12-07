package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountConflictException;
import com.yunect.msgflow.identity.api.AccountManagement;
import com.yunect.msgflow.identity.api.AccountAdministratorManagement;
import com.yunect.msgflow.identity.api.LastAccountAdministratorException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Arrays;
import java.util.function.Consumer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;
import org.yunect.foundation.security.WeakCredentialException;

/** 仅使用经登录验证的产品身份；密码不出现在响应中。 */
@RestController
@RequestMapping("/api/accounts")
@ConditionalOnProperty(prefix="msgflow.accounts",name="enabled",havingValue="true")
final class AccountManagementController {
    private final AccountManagement accounts;
    private final AccountAdministratorManagement administrators;
    AccountManagementController(AccountManagement accounts,AccountAdministratorManagement administrators) { this.accounts=accounts;this.administrators=administrators; }
    record CreateInput(String loginName,String subjectId,char[] password) { }
    record PasswordInput(String loginName,Long version,char[] password) { }
    record StatusInput(String loginName,Long version,Boolean enabled) { }
    record RoleInput(String subjectId,Boolean enabled) { }

    @PostMapping ResponseEntity<Void> create(HttpServletRequest request,JwtAuthenticationToken auth,@RequestBody CreateInput input) {
        try { return run(request,auth,actor -> {if(input==null||input.password()==null)throw new IllegalArgumentException();accounts.create(actor,input.loginName(),input.subjectId(),input.password());}); }
        finally { if(input!=null&&input.password()!=null)Arrays.fill(input.password(),'\0'); }
    }
    @PutMapping("/password") ResponseEntity<Void> password(HttpServletRequest request,JwtAuthenticationToken auth,@RequestBody PasswordInput input) {
        try { return run(request,auth,actor -> {if(input==null||input.version()==null||input.password()==null)throw new IllegalArgumentException();accounts.changePassword(actor,input.loginName(),input.version(),input.password());}); }
        finally { if(input!=null&&input.password()!=null)Arrays.fill(input.password(),'\0'); }
    }
    @PutMapping("/status") ResponseEntity<Void> status(HttpServletRequest request,JwtAuthenticationToken auth,@RequestBody StatusInput input) {
        return run(request,auth,actor -> {if(input==null||input.version()==null||input.enabled()==null)throw new IllegalArgumentException();accounts.setEnabled(actor,input.loginName(),input.version(),input.enabled());});
    }
    @PutMapping("/administrators") ResponseEntity<Void> administrator(HttpServletRequest request,JwtAuthenticationToken auth,@RequestBody RoleInput input) {
        return run(request,auth,actor -> {if(input==null||input.enabled()==null)throw new IllegalArgumentException();administrators.set(actor,input.subjectId(),input.enabled());});
    }
    private ResponseEntity<Void> run(HttpServletRequest request,JwtAuthenticationToken auth,Consumer<AccountManagement.Actor> operation) {
        if(!request.isSecure())return failure(HttpStatus.FORBIDDEN);
        var identity=EmployeeIdentity.fromAuthentication(auth);if(identity.isEmpty())return failure(HttpStatus.FORBIDDEN);
        var person=identity.get();
        try { operation.accept(new AccountManagement.Actor(person.issuer(),person.tenantId(),person.subjectId()));return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build(); }
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(AccountConflictException|LastAccountAdministratorException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException|WeakCredentialException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static ResponseEntity<Void> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
