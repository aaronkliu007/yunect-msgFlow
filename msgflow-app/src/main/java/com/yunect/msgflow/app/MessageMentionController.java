package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@ConditionalOnProperty(prefix="msgflow.core.mentions",name="enabled",havingValue="true")
final class MessageMentionController {
 private final MessageMentionWriter writer;private final MessageMentions mentions;
 MessageMentionController(MessageMentionWriter writer,MessageMentions mentions){this.writer=writer;this.mentions=mentions;}
 record Input(String messageId,String content,String replyTo,List<String> recipients){}
 @GetMapping("/api/mentions/capability") ResponseEntity<Map<String,Boolean>> capability(JwtAuthenticationToken auth){if(EmployeeIdentity.fromAuthentication(auth).isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("available",true));}
 @PostMapping("/api/conversations/{conversationId}/mentioned-messages") ResponseEntity<MessageWriter.Receipt> send(JwtAuthenticationToken auth,@PathVariable String conversationId,@RequestBody Input input){
  var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{if(input==null||input.recipients()==null||input.recipients().isEmpty())throw new IllegalArgumentException("Missing recipients");return writer.sendMention(actor.get(),conversationId,input.messageId(),input.content(),input.replyTo(),input.recipients()).map(x->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(x)).orElseGet(()->ResponseEntity.notFound().build());}
  catch(MessageConflictException e){return ResponseEntity.status(HttpStatus.CONFLICT).build();}catch(IllegalArgumentException e){return ResponseEntity.badRequest().build();}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
 @GetMapping("/api/mentions/unread-count") ResponseEntity<Map<String,Long>> unreadCount(JwtAuthenticationToken auth){var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("count",mentions.unreadCount(actor.get())));}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}}
 @GetMapping("/api/mentions") ResponseEntity<List<MessageMentions.Entry>> list(JwtAuthenticationToken auth,@RequestParam(defaultValue="20") String limit,@RequestParam(required=false) String beforeTime,@RequestParam(required=false) String beforeConversation,@RequestParam(required=false) String beforeMessage){
  var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{boolean any=beforeTime!=null||beforeConversation!=null||beforeMessage!=null;if(any&&(beforeTime==null||beforeConversation==null||beforeMessage==null))throw new IllegalArgumentException("Incomplete cursor");var cursor=any?new MessageMentions.Cursor(Instant.parse(beforeTime),beforeConversation,beforeMessage):null;return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(mentions.list(actor.get(),Integer.parseInt(limit),cursor));}
  catch(IllegalArgumentException|java.time.DateTimeException e){return ResponseEntity.badRequest().build();}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
}
