package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.DirectConversations;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DirectConversationControllerTest {
    @Test void derivesActorFromAuthenticationAndReturnsNoStore() {
        var service=mock(DirectConversations.class);var controller=new DirectConversationController(service);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice")
            .audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://id.test","tenant","alice");
        when(service.open(actor,"bob")).thenReturn(Optional.of("conversation"),Optional.empty());
        var first=controller.open(auth,new DirectConversationController.Input("bob"));
        assertEquals(HttpStatus.OK,first.getStatusCode());assertEquals("conversation",first.getBody().conversationId());
        assertTrue(first.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(HttpStatus.NOT_FOUND,controller.open(auth,new DirectConversationController.Input("bob")).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,controller.open(null,new DirectConversationController.Input("bob")).getStatusCode());
        when(service.open(actor,"bob")).thenThrow(new IllegalStateException("unavailable"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,controller.open(auth,new DirectConversationController.Input("bob")).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.open(auth,null).getStatusCode());
    }
}
