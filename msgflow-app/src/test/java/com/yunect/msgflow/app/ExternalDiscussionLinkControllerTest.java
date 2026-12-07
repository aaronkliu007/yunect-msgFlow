package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.ExternalDiscussionLinks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExternalDiscussionLinkControllerTest {
    @Test void fixesTargetProductAndPassesDistinctTenantThroughPermissionContract() {
        var links=mock(ExternalDiscussionLinks.class);var controller=new ExternalDiscussionLinkController(links,"https://devflow.example.test");
        var token=Jwt.withTokenValue("local").header("alg","none").issuer("https://msgflow.local").subject("alice").audience(List.of("msgflow"))
            .claim("client_id","desktop").claim("tenant_id","chat-tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(token,List.of());var actor=new ChatIdentity("https://msgflow.local","chat-tenant","alice");
        var id=UUID.randomUUID();var item=new ExternalDiscussionLinks.WorkItem("https://devflow.example.test","dev-tenant","project",id);
        var source=new DiscussionLinks.Source("room",List.of("message"));
        when(links.link(actor,item,source)).thenReturn(true);when(links.source(actor,item)).thenReturn(Optional.of(source));
        assertEquals(HttpStatus.OK,controller.link(auth,"dev-tenant","project",id.toString(),new ExternalDiscussionLinkController.Input("room",List.of("message"))).getStatusCode());
        assertEquals(source,controller.source(auth,"dev-tenant","project",id.toString()).getBody());
        assertEquals(HttpStatus.FORBIDDEN,controller.source(null,"dev-tenant","project",id.toString()).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.source(auth,"dev-tenant","project","invalid").getStatusCode());
        verify(links).link(actor,item,source);verify(links).source(actor,item);
    }
}
