package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.DirectConversationInfo;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations/{conversationId}/direct-info")
@ConditionalOnProperty(prefix="msgflow.core",name={"direct.enabled","directory.enabled"},havingValue="true")
final class DirectConversationInfoController {
    private final DirectConversationInfo info;
    DirectConversationInfoController(DirectConversationInfo info){this.info=info;}
    @GetMapping ResponseEntity<DirectConversationInfo.Display> describe(JwtAuthenticationToken authentication,@PathVariable String conversationId){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return info.describe(actor.get(),conversationId).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
