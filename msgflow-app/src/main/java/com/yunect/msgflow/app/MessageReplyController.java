package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.*;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(prefix="msgflow.core.replies",name="enabled",havingValue="true")
final class MessageReplyController {
 private final MessageReplyWriter writer;private final MessageReplyReferences references;
 MessageReplyController(MessageReplyWriter writer,MessageReplyReferences references){this.writer=writer;this.references=references;}
 record Input(String messageId,String content,String replyTo){}
 record ReferencesInput(List<String> messageIds){}
 @GetMapping("/api/message-replies/capability") Map<String,Boolean> capability(){return Map.of("available",true);}
 @PostMapping("/api/conversations/{conversationId}/message-replies") ResponseEntity<MessageWriter.Receipt> send(JwtAuthenticationToken authentication,@PathVariable String conversationId,@RequestBody Input input){
  var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{if(input==null)throw new IllegalArgumentException("Invalid input");return writer.sendReply(actor.get(),conversationId,input.messageId(),input.content(),input.replyTo()).map(x->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(x)).orElseGet(()->ResponseEntity.notFound().build());}
  catch(MessageConflictException conflict){return ResponseEntity.status(HttpStatus.CONFLICT).build();}catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
 @PostMapping("/api/conversations/{conversationId}/message-replies/references") ResponseEntity<List<MessageReplyReferences.Reference>> references(JwtAuthenticationToken authentication,@PathVariable String conversationId,@RequestBody ReferencesInput input){
  var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{if(input==null)throw new IllegalArgumentException("Invalid input");return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(references.visibleReplyReferences(actor.get(),conversationId,input.messageIds()));}
  catch(IllegalArgumentException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
}
