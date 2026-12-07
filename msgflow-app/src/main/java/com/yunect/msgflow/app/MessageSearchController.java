package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.MessageSearch;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/messages/search")
@ConditionalOnProperty(prefix="msgflow.core.storage",name="enabled",havingValue="true")
final class MessageSearchController {
 private final MessageSearch search;
 MessageSearchController(MessageSearch search){this.search=search;}
 @GetMapping ResponseEntity<List<MessageSearch.Entry>> search(JwtAuthenticationToken authentication,@RequestParam String keyword,@RequestParam(defaultValue="20") String limit,@RequestParam(required=false) String afterTime,@RequestParam(required=false) String afterConversation,@RequestParam(required=false) String afterMessage){
  var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
  try{boolean noCursor=afterTime==null&&afterConversation==null&&afterMessage==null;if(!noCursor&&(afterTime==null||afterConversation==null||afterMessage==null))throw new IllegalArgumentException("Incomplete cursor");var cursor=noCursor?null:new MessageSearch.Cursor(java.time.Instant.parse(afterTime),afterConversation,afterMessage);return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(search.searchVisibleMessages(actor.get(),keyword,Integer.parseInt(limit),cursor));}
  catch(IllegalArgumentException|java.time.DateTimeException invalid){return ResponseEntity.badRequest().build();}catch(IllegalStateException unavailable){return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();}
 }
}
