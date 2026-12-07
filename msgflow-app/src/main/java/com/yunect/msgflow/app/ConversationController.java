package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.JoinedConversations;
import com.yunect.msgflow.core.api.RecentConversations;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations")
@ConditionalOnProperty(prefix = "msgflow.core.storage", name = "enabled", havingValue = "true")
final class ConversationController {
    private final JoinedConversations conversations;
    private final RecentConversations recent;
    ConversationController(JoinedConversations conversations, RecentConversations recent) { this.conversations = conversations; this.recent = recent; }

    @GetMapping
    ResponseEntity<List<String>> joined(JwtAuthenticationToken authentication, @RequestParam(defaultValue = "50") String limit,
            @RequestParam(required = false) String after) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(conversations.listJoinedConversations(actor.get(),Integer.parseInt(limit),after));
        } catch (IllegalArgumentException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }
    @GetMapping("/recent")
    ResponseEntity<List<RecentConversations.Entry>> recent(JwtAuthenticationToken authentication, @RequestParam(defaultValue = "50") String limit,
            @RequestParam(required = false) String afterTime, @RequestParam(required = false) String afterId) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if ((afterTime == null) != (afterId == null)) throw new IllegalArgumentException("Incomplete cursor");
            var cursor=afterTime==null?null:new RecentConversations.Cursor(java.time.Instant.parse(afterTime),afterId);
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(recent.listRecentConversations(actor.get(),Integer.parseInt(limit),cursor));
        } catch (IllegalArgumentException | java.time.DateTimeException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }
}
