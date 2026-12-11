package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.MessageReadState;
import java.util.List;
import java.util.Map;
import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/conversations/read-state")
@ConditionalOnProperty(prefix="msgflow.core.read-state",name="enabled",havingValue="true")
final class MessageReadStateController {
 private final MessageReadState state;
 MessageReadStateController(MessageReadState state){this.state=state;}
 record CountsInput(List<String> conversationIds){}
 record ReadInput(String messageId){}
 @GetMapping("/capability") Map<String,Boolean> capability(){return Map.of("available",true);}
 @GetMapping("/unread") ResponseEntity<List<MessageReadState.UnreadConversation>> unread(JwtAuthenticationToken auth,@RequestParam(defaultValue="20") int limit,@RequestParam(required=false) Instant before,@RequestParam(required=false) String afterConversation){
  var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(state.unreadConversations(actor.get(),limit,before,afterConversation));}catch(IllegalArgumentException|NullPointerException e){return ResponseEntity.badRequest().build();}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
 @PostMapping("/counts") ResponseEntity<Map<String,Long>> counts(JwtAuthenticationToken auth,@RequestBody CountsInput input){
  var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(state.unreadCounts(actor.get(),input.conversationIds()));}catch(IllegalArgumentException|NullPointerException e){return ResponseEntity.badRequest().build();}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
 @PostMapping("/{conversation}/read") ResponseEntity<Void> read(JwtAuthenticationToken auth,@PathVariable String conversation,@RequestBody ReadInput input){
  var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{return state.markRead(actor.get(),conversation,input.messageId())?ResponseEntity.noContent().build():ResponseEntity.notFound().build();}catch(IllegalArgumentException|NullPointerException e){return ResponseEntity.badRequest().build();}catch(IllegalStateException e){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
}
