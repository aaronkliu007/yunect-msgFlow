package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.DirectConversations;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/direct-conversations")
@ConditionalOnProperty(prefix="msgflow.core.direct",name="enabled",havingValue="true")
final class DirectConversationController {
    private final DirectConversations conversations;
    DirectConversationController(DirectConversations conversations){this.conversations=conversations;}
    record Input(String targetSubjectId) { }
    record Result(String conversationId) { }
    @PostMapping ResponseEntity<Result> open(JwtAuthenticationToken authentication,@RequestBody Input input) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(input==null)throw new IllegalArgumentException("Invalid request");
            return conversations.open(actor.get(),input.targetSubjectId())
                .map(id->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Result(id))).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        } catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
