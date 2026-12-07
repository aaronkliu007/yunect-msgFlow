package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.ContactDirectory;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContactDirectoryControllerTest {
    @Test void onlyUsesVerifiedActorAndFailsClosedForMalformedDirectoryResults() {
        var directory=mock(ContactDirectory.class);var controller=new ContactDirectoryController(directory);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice")
            .audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://id.test","tenant","alice");
        when(directory.search(actor,"研发",null)).thenReturn(new ContactDirectory.Page(List.of(new ContactDirectory.Contact("bob","小王","研发中心")),null));
        var result=controller.search(auth,"研发",null);assertEquals(HttpStatus.OK,result.getStatusCode());
        assertEquals("小王",result.getBody().items().getFirst().displayName());assertTrue(result.getHeaders().getCacheControl().contains("no-store"));
        assertEquals(HttpStatus.FORBIDDEN,controller.search(null,"研发",null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.search(auth," ",null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.search(auth,"x","x\n").getStatusCode());
        when(directory.search(actor,"bad",null)).thenReturn(new ContactDirectory.Page(List.of(new ContactDirectory.Contact("bob","","")),null));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,controller.search(auth,"bad",null).getStatusCode());
        when(directory.search(actor,"error",null)).thenThrow(new IllegalStateException("offline"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,controller.search(auth,"error",null).getStatusCode());
        when(directory.search(actor,"denied",null)).thenThrow(new SecurityException("denied"));
        assertEquals(HttpStatus.FORBIDDEN,controller.search(auth,"denied",null).getStatusCode());
        verify(directory,never()).search(any(),eq(" "),any());
    }
}
