package com.yunect.msgflow.app;

import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 仅报告当前浏览器会话是否可使用 DevFlow，不返回令牌或业务数据。 */
@RestController
@ConditionalOnProperty(prefix="msgflow.devflow.session",name="enabled",havingValue="true")
final class DevFlowSessionController {
    private final DevFlowSessionCredentials credentials;
    DevFlowSessionController(DevFlowSessionCredentials credentials){this.credentials=credentials;}
    record Status(boolean connected) {}
    @GetMapping("/api/devflow/session") ResponseEntity<Status> status(){
        try {return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Status(credentials.currentToken()!=null));}
        catch(RuntimeException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).cacheControl(CacheControl.noStore()).build();}
    }
    @GetMapping("/oauth2/authorized/devflow") ResponseEntity<Void> complete(@RequestParam(required=false) String error){
        return ResponseEntity.status(HttpStatus.SEE_OTHER).cacheControl(CacheControl.noStore())
            .location(URI.create(error==null?"/?devflow=connected":"/?devflow=error")).build();
    }
}
