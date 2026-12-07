package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.MessageAccess;
import com.yunect.msgflow.core.api.MessageHistory;
import com.yunect.msgflow.core.api.MessageContext;
import com.yunect.msgflow.core.api.VisibleMessageSenders;
import com.yunect.msgflow.core.api.MessageConflictException;
import com.yunect.msgflow.core.api.MessageWriter;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/conversations/{conversationId}/messages")
@ConditionalOnProperty(prefix = "msgflow.core.storage", name = "enabled", havingValue = "true")
final class MessageController {
    private final MessageAccess messages;
    private final MessageWriter writer;
    private final MessageHistory history;
    private final MessageContext context;
    private final VisibleMessageSenders senders;
    MessageController(MessageAccess messages, MessageWriter writer, MessageHistory history, MessageContext context, VisibleMessageSenders senders) { this.messages = messages; this.writer = writer; this.history = history; this.context=context; this.senders=senders; }

    record Input(String messageId, String content) { }
    @PostMapping
    ResponseEntity<MessageWriter.Receipt> send(JwtAuthenticationToken authentication, @PathVariable String conversationId, @RequestBody Input input) {
        var actor = EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if (input == null) throw new IllegalArgumentException("Invalid input");
            return writer.send(actor.get(), conversationId, input.messageId(), input.content())
                    .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.notFound().build());
        } catch (MessageConflictException conflict) { return ResponseEntity.status(HttpStatus.CONFLICT).build(); }
        catch (IllegalArgumentException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }
    @GetMapping
    ResponseEntity<java.util.List<MessageHistory.Entry>> list(JwtAuthenticationToken authentication,
            @PathVariable String conversationId, @RequestParam(defaultValue = "50") String limit,
            @RequestParam(required = false) String beforeTime, @RequestParam(required = false) String beforeId) {
        var actor = EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            if ((beforeTime == null) != (beforeId == null)) throw new IllegalArgumentException("Incomplete cursor");
            var cursor = beforeTime == null ? null : new MessageHistory.Cursor(java.time.Instant.parse(beforeTime), beforeId);
            return history.listVisibleMessages(actor.get(), conversationId, Integer.parseInt(limit), cursor)
                    .map(entries -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(entries))
                    .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalArgumentException | java.time.DateTimeException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }

    record DetailsInput(java.util.List<String> messageIds) { }
    @PostMapping("/details")
    ResponseEntity<java.util.List<MessageHistory.Entry>> details(JwtAuthenticationToken authentication,@PathVariable String conversationId,@RequestBody DetailsInput input){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try{if(input==null)throw new IllegalArgumentException("Invalid input");return context.visibleMessageDetails(actor.get(),conversationId,input.messageIds()).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->ResponseEntity.notFound().build());}
        catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }

    record SenderInput(java.util.List<String> subjectIds) { }
    @PostMapping("/senders")
    ResponseEntity<java.util.List<VisibleMessageSenders.Sender>> senders(JwtAuthenticationToken authentication,@PathVariable String conversationId,@RequestBody SenderInput input){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try{if(input==null)throw new IllegalArgumentException("Invalid input");return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(senders.visibleSenders(actor.get(),conversationId,input.subjectIds()));}
        catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }

    @GetMapping("/{messageId}/context")
    ResponseEntity<MessageContext.Window> context(JwtAuthenticationToken authentication,@PathVariable String conversationId,@PathVariable String messageId){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try{return context.aroundVisibleMessage(actor.get(),conversationId,messageId,25).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->ResponseEntity.notFound().build());}
        catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }
    @GetMapping("/after")
    ResponseEntity<java.util.List<MessageHistory.Entry>> after(JwtAuthenticationToken authentication,@PathVariable String conversationId,@RequestParam String afterTime,@RequestParam String afterId,@RequestParam(defaultValue="50") String limit){
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try{return context.listVisibleMessagesAfter(actor.get(),conversationId,Integer.parseInt(limit),new MessageHistory.Cursor(java.time.Instant.parse(afterTime),afterId)).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->ResponseEntity.notFound().build());}
        catch(IllegalArgumentException|java.time.DateTimeException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
    }

    @GetMapping("/{messageId}")
    ResponseEntity<Map<String, String>> read(JwtAuthenticationToken authentication, @PathVariable String conversationId, @PathVariable String messageId) {
        var actor = EmployeeIdentity.fromAuthentication(authentication);
        if (actor.isEmpty()) return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        try {
            return messages.readVisiblePreview(actor.get(), conversationId, messageId)
                    .map(content -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("messageId", messageId, "content", content)))
                    .orElseGet(() -> ResponseEntity.notFound().build());
        } catch (IllegalArgumentException invalid) { return ResponseEntity.badRequest().build(); }
        catch (IllegalStateException unavailable) { return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build(); }
    }
}
