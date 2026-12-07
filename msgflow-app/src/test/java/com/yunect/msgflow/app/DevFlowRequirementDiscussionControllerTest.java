package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks.Source;
import com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.HttpClientErrorException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DevFlowRequirementDiscussionControllerTest {
    @Test void requiresBothPermissionsAndRechecksDevFlowOnRead() {
        var lookup=mock(DevFlowApiKeyLookup.class);var links=mock(ExternalObjectDiscussionLinks.class);
        var controller=new DevFlowRequirementDiscussionController(lookup,links,"https://devflow.test");
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice").audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","chat").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        var actor=new ChatIdentity("https://id.test","chat","alice");var target=new ExternalObjectDiscussionLinks.Target("https://devflow.test","dev","project","REQUIREMENT",id);var source=new Source("room",List.of("message"));
        var input=new DevFlowRequirementDiscussionController.Link("dev","project",id,"room",List.of("message"));
        when(links.link(actor,target,source)).thenReturn(true);assertEquals(HttpStatus.NO_CONTENT,controller.link(auth,key,input).getStatusCode());
        var order=inOrder(lookup,links);order.verify(lookup).authorizeRequirementLink(key,"dev","project",id);order.verify(links).link(actor,target,source);
        when(links.source(actor,target)).thenReturn(Optional.of(source));
        var query=new DevFlowRequirementDiscussionController.Query("dev","project",id);
        assertEquals(source,controller.read(auth,key,query).getBody());verify(lookup,times(2)).authorizeRequirementRead(key,"dev","project",id);
        doThrow(HttpClientErrorException.create(HttpStatus.FORBIDDEN,"denied",HttpHeaders.EMPTY,null,null)).when(lookup).authorizeRequirementLink(key,"dev","project",id);
        assertEquals(HttpStatus.FAILED_DEPENDENCY,controller.link(auth,key,input).getStatusCode());verify(links,times(1)).link(actor,target,source);
        assertEquals(HttpStatus.FORBIDDEN,controller.link(null,key,input).getStatusCode());
    }
}
