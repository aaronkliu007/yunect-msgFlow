package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.WorkItemCards;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WorkItemCardControllerTest {
    @Test void cardEndpointsPreserveAuthorizationAndDoNotCache() {
        var cards=mock(WorkItemCards.class);var controller=new WorkItemCardController(cards,new DraftHandoffLink("https://devflow.test"));
        var jwt=Jwt.withTokenValue("token").header("alg","RS256").issuer("https://id.test").audience(java.util.List.of("msgflow-api")).claim("client_id","desktop").claim("sid","session").claim("tenant_id","tenant").subject("alice").build();
        var auth=new JwtAuthenticationToken(jwt,java.util.List.of());var actor=new ChatIdentity("https://id.test","tenant","alice");
        var item=new DiscussionLinks.WorkItem("project",UUID.randomUUID());
        when(cards.publish(actor,item)).thenReturn(Optional.of(new WorkItemCards.Publication("message",WorkItemCards.Status.PENDING)));
        var publish=controller.publish(auth,"project",item.workItemId().toString());
        assertEquals(HttpStatus.OK,publish.getStatusCode());assertEquals(WorkItemCards.Status.PENDING,publish.getBody().status());
        assertTrue(publish.getHeaders().getCacheControl().contains("no-store"));
        when(cards.read(actor,"room","message")).thenReturn(Optional.of(new WorkItemCards.Card(true,null,null)));
        var restricted=controller.read(auth,"room","message");assertTrue(restricted.getBody().restricted());assertNull(restricted.getBody().url());
        when(cards.read(actor,"room","message")).thenReturn(Optional.of(new WorkItemCards.Card(false,item,new WorkItemCards.Details("事项","TASK"))));
        assertEquals("https://devflow.test/#/work-item?tenant=tenant&project=project&id="+item.workItemId(),controller.read(auth,"room","message").getBody().url());
        when(cards.read(actor,"room","message")).thenThrow(new IllegalStateException("unavailable"));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,controller.read(auth,"room","message").getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND,controller.read(auth,"room","missing").getStatusCode());
    }
}
