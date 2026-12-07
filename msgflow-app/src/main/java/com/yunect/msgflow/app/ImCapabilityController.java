package com.yunect.msgflow.app;

import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 仅向登录员工报告当前包是否安装并启用了实时连接。 */
@RestController
final class ImCapabilityController {
    private final Environment environment;private final ResourceLoader resources;
    ImCapabilityController(Environment environment,ResourceLoader resources){this.environment=environment;this.resources=resources;}
    @GetMapping("/api/im/capability")
    ResponseEntity<Map<String,Boolean>> capability(JwtAuthenticationToken auth){
        if(EmployeeIdentity.fromAuthentication(auth).isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).cacheControl(CacheControl.noStore()).build();
        boolean enabled=environment.getProperty("msgflow.im.credentials.enabled",Boolean.class,false)
            &&resources.getResource("classpath:static/assets/easemob-refresh.js").exists();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("available",enabled));
    }
}
