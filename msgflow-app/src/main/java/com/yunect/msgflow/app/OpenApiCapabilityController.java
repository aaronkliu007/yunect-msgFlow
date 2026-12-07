package com.yunect.msgflow.app;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(prefix="msgflow.openapi",name="enabled",havingValue="true")
final class OpenApiCapabilityController {
    @GetMapping("/open-api/v1/capabilities") ResponseEntity<Map<String,String>> capabilities(@AuthenticationPrincipal OpenApiClient client){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("clientId",client.clientId(),"tenantId",client.tenantId()));
    }
}
