package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.*;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GroupMemberControllerTest {
 @Test void usesCurrentActorForMemberManagementAndDoesNotExposeDeniedGroups(){
  var service=mock(GroupConversations.class);var controller=new GroupConversationController(service);
  var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice").audience(List.of("msgflow-api")).claim("tenant_id","tenant").claim("client_id","desktop").claim("sid","session").build();
  var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://id.test","tenant","alice");
  when(service.members(actor,"room")).thenReturn(Optional.of(List.of(new GroupConversations.Member("alice","Alice",true))),Optional.empty());
  var result=controller.members(auth,"room");assertEquals(HttpStatus.OK,result.getStatusCode());assertTrue(result.getHeaders().getCacheControl().contains("no-store"));assertEquals(HttpStatus.NOT_FOUND,controller.members(auth,"room").getStatusCode());
  when(service.addMember(actor,"room","bob")).thenReturn(true);assertEquals(HttpStatus.NO_CONTENT,controller.addMember(auth,"room",new GroupConversationController.MemberInput("bob")).getStatusCode());
  assertEquals(HttpStatus.NOT_FOUND,controller.removeMember(auth,"room",new GroupConversationController.MemberInput("bob")).getStatusCode());assertEquals(HttpStatus.FORBIDDEN,controller.members(null,"room").getStatusCode());
  when(service.leave(actor,"room")).thenReturn(true,false);assertEquals(HttpStatus.NO_CONTENT,controller.leave(auth,"room").getStatusCode());assertEquals(HttpStatus.NOT_FOUND,controller.leave(auth,"room").getStatusCode());assertEquals(HttpStatus.FORBIDDEN,controller.leave(null,"room").getStatusCode());
  when(service.transferOwner(actor,"room","bob")).thenReturn(true,false);assertEquals(HttpStatus.NO_CONTENT,controller.transferOwner(auth,"room",new GroupConversationController.MemberInput("bob")).getStatusCode());assertEquals(HttpStatus.NOT_FOUND,controller.transferOwner(auth,"room",new GroupConversationController.MemberInput("bob")).getStatusCode());assertEquals(HttpStatus.FORBIDDEN,controller.transferOwner(null,"room",new GroupConversationController.MemberInput("bob")).getStatusCode());
 }
}
