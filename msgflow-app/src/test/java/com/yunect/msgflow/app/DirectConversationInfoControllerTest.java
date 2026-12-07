package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.DirectConversationInfo;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DirectConversationInfoControllerTest {
    @Test void exposesNamesOnlyThroughTheAuthorizedCurrentMember() {
        var info=mock(DirectConversationInfo.class);var controller=new DirectConversationInfoController(info);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice").audience(List.of("msgflow-api"))
            .claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://id.test","tenant","alice");
        when(info.describe(actor,"room")).thenReturn(Optional.of(new DirectConversationInfo.Display("bob","Bob",true)));
        var result=controller.describe(auth,"room");assertEquals("Bob",result.getBody().displayName());assertTrue(result.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(HttpStatus.NOT_FOUND,controller.describe(auth,"missing").getStatusCode());assertEquals(HttpStatus.FORBIDDEN,controller.describe(null,"room").getStatusCode());
    }
}
