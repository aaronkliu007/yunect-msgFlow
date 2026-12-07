package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.*;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** 当前操作人来自登录身份，目录与角色授权由 msgFlow 自有模块决定。 */
@RestController
@RequestMapping("/api/directory")
@ConditionalOnProperty(prefix="msgflow.core",name={"storage.enabled","directory.enabled"},havingValue="true")
final class EmployeeDirectoryController {
    private final EmployeeDirectory employees;
    private final DirectoryRoleManagement roles;
    private final DirectoryAdministration authorization;
    EmployeeDirectoryController(EmployeeDirectory employees,DirectoryRoleManagement roles,DirectoryAdministration authorization){this.employees=employees;this.roles=roles;this.authorization=authorization;}
    record RoleInput(String subjectId,Boolean enabled) { }
    record EmployeeInput(String subjectId,String displayName,String organization,Boolean enabled,Long version) { }
    @GetMapping("/capability") ResponseEntity<Map<String,Boolean>> capability(JwtAuthenticationToken authentication) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("manage",authorization.canManage(actor.get())));}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/employees") ResponseEntity<EmployeeDirectory.EmployeePage> list(JwtAuthenticationToken authentication,
            @RequestParam(defaultValue="") String keyword,@RequestParam(required=false) String after) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(employees.list(actor.get(),keyword,after));}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PutMapping("/employees") ResponseEntity<EmployeeDirectory.Employee> save(JwtAuthenticationToken authentication,@RequestBody EmployeeInput input) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{if(input==null||input.enabled()==null||input.version()==null)throw new IllegalArgumentException("Invalid employee");
            var employee=new EmployeeDirectory.Employee(input.subjectId(),input.displayName(),input.organization(),input.enabled(),input.version());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(employees.save(actor.get(),employee));}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(DirectoryConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/employee") ResponseEntity<EmployeeDirectory.Employee> find(JwtAuthenticationToken authentication,@RequestParam String subjectId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return employees.find(actor.get(),subjectId).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/administrators") ResponseEntity<DirectoryRoleManagement.RoleStatus> role(JwtAuthenticationToken authentication,@RequestParam String subjectId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(roles.status(actor.get(),subjectId));}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PutMapping("/administrators") ResponseEntity<Void> setRole(JwtAuthenticationToken authentication,@RequestBody RoleInput input) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{if(input==null||input.enabled()==null)throw new IllegalArgumentException("Invalid role");roles.set(actor.get(),input.subjectId(),input.enabled());return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();}
        catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
