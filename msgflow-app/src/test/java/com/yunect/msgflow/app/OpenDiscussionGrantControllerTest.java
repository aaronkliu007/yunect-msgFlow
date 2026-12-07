package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.OpenDiscussionGrants;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class OpenDiscussionGrantControllerTest {
    @Test void employeeCreatesGrantAndOnlyConfiguredProductCanRead() {
        var grants=mock(OpenDiscussionGrants.class);var controller=new OpenDiscussionGrantController(grants,"devflow","https://devflow.test");
        var jwt=Jwt.withTokenValue("session").header("alg","none").issuer("https://msgflow.local").subject("alice").audience(List.of("msgflow"))
            .claim("client_id","local").claim("tenant_id","chat-tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://msgflow.local","chat-tenant","alice");
        var id=UUID.randomUUID();String secret="grant1-"+UUID.randomUUID();var source=new DiscussionLinks.Source("room",List.of("message"));
        when(grants.create(actor,id,secret,"devflow",source,"已整理的内容")).thenReturn(true);
        var draft=new OpenDiscussionGrants.Draft(source,List.of("hello"),"hello");when(grants.read("devflow","chat-tenant",id,secret)).thenReturn(Optional.of(draft));
        assertEquals(HttpStatus.NO_CONTENT,controller.create(auth,"room",new OpenDiscussionGrantController.Create(id,secret,List.of("message"),"已整理的内容")).getStatusCode());
        assertEquals(draft,controller.read(new OpenApiClient("devflow","chat-tenant"),new OpenDiscussionGrantController.Read(id,secret)).getBody());
        assertEquals(HttpStatus.FORBIDDEN,controller.read(new OpenApiClient("other","chat-tenant"),new OpenDiscussionGrantController.Read(id,secret)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,controller.create(null,"room",new OpenDiscussionGrantController.Create(id,secret,List.of("message"),"已整理的内容")).getStatusCode());
        var itemId=UUID.randomUUID();var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem("https://devflow.test","dev-tenant","project",itemId);
        when(grants.complete("devflow","chat-tenant",id,secret,item)).thenReturn(true);when(grants.source("chat-tenant",item)).thenReturn(Optional.of(source));
        assertEquals(HttpStatus.NO_CONTENT,controller.complete(new OpenApiClient("devflow","chat-tenant"),new OpenDiscussionGrantController.Complete(id,secret,"dev-tenant","project",itemId)).getStatusCode());
        var completion=new OpenDiscussionGrantController.Complete(id,secret,"dev-tenant","project",itemId);
        when(grants.publish("devflow","chat-tenant",id,secret,item)).thenReturn(true);
        assertEquals(HttpStatus.NO_CONTENT,controller.publish(new OpenApiClient("devflow","chat-tenant"),completion).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,controller.publish(new OpenApiClient("other","chat-tenant"),completion).getStatusCode());
        when(grants.publish("devflow","chat-tenant",id,secret,item)).thenReturn(false);
        assertEquals(HttpStatus.NOT_FOUND,controller.publish(new OpenApiClient("devflow","chat-tenant"),completion).getStatusCode());
        assertEquals(source,controller.source(new OpenApiClient("devflow","chat-tenant"),new OpenDiscussionGrantController.Query("dev-tenant","project",itemId)).getBody());
        assertEquals(HttpStatus.FORBIDDEN,controller.source(new OpenApiClient("other","chat-tenant"),new OpenDiscussionGrantController.Query("dev-tenant","project",itemId)).getStatusCode());
        verify(grants).create(actor,id,secret,"devflow",source,"已整理的内容");
    }
}
