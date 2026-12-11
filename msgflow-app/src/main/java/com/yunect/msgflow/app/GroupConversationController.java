package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.GroupConversations;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/group-conversations")
@ConditionalOnProperty(prefix="msgflow.core.group",name="enabled",havingValue="true")
final class GroupConversationController {
    private final GroupConversations groups;
    GroupConversationController(GroupConversations groups){this.groups=groups;}
    record Input(String operationId,String name,List<String> memberIds) { }
    record MemberInput(String subjectId) { }
    record Created(String conversationId) { }
    @PostMapping ResponseEntity<Created> create(JwtAuthenticationToken auth,@RequestBody Input input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {if(input==null)throw new IllegalArgumentException("Invalid input");
            return groups.create(actor.get(),input.operationId(),input.name(),input.memberIds()).map(id->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new Created(id))).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        } catch(GroupConversations.Conflict conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/capability") ResponseEntity<java.util.Map<String,Boolean>> capability(JwtAuthenticationToken auth) {
        if(EmployeeIdentity.fromAuthentication(auth).isEmpty())return failure(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(java.util.Map.of("available",true));
    }
    @GetMapping("/{id}") ResponseEntity<GroupConversations.Group> get(JwtAuthenticationToken auth,@PathVariable String id){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return groups.describe(actor.get(),id).map(item->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(item)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping("/{id}/members") ResponseEntity<List<GroupConversations.Member>> members(JwtAuthenticationToken auth,@PathVariable String id){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return groups.members(actor.get(),id).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->failure(HttpStatus.NOT_FOUND));}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/{id}/members/add") ResponseEntity<Void> addMember(JwtAuthenticationToken auth,@PathVariable String id,@RequestBody MemberInput input){return changeMember(auth,id,input,true);}
    @PostMapping("/{id}/members/remove") ResponseEntity<Void> removeMember(JwtAuthenticationToken auth,@PathVariable String id,@RequestBody MemberInput input){return changeMember(auth,id,input,false);}
    @PostMapping("/{id}/owner") ResponseEntity<Void> transferOwner(JwtAuthenticationToken auth,@PathVariable String id,@RequestBody MemberInput input){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid member");return groups.transferOwner(actor.get(),id,input.subjectId())?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/{id}/leave") ResponseEntity<Void> leave(JwtAuthenticationToken auth,@PathVariable String id){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{return groups.leave(actor.get(),id)?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private ResponseEntity<Void> changeMember(JwtAuthenticationToken auth,String id,MemberInput input,boolean adding){
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid member");boolean changed=adding?groups.addMember(actor.get(),id,input.subjectId()):groups.removeMember(actor.get(),id,input.subjectId());return changed?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
