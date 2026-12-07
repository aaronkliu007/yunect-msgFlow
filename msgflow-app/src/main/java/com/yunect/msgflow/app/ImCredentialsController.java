package com.yunect.msgflow.app;

import com.yunect.msgflow.im.api.ImUserCredentials;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/** 只为当前登录员工签发其自己的连接凭据。 */
@RestController
@ConditionalOnProperty(prefix="msgflow.im.credentials",name="enabled",havingValue="true")
final class ImCredentialsController {
    private final ImUserCredentials service;
    ImCredentialsController(ImUserCredentials service){this.service=service;}
    @PostMapping("/api/im/credentials")
    ResponseEntity<ImUserCredentials.Credential> issue(JwtAuthenticationToken authentication){
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.issue(actor.get()));}
        catch(IllegalStateException failure){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();}
    }
}
