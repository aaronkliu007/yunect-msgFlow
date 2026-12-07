package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DiscussionDraftCompletionControllerTest {
    @Test void attachesOnlyTheVerifiedDevFlowReceiptAndRechecksBothPermissions() throws Exception {
        var gateway=mock(DevFlowWorkItemAuthorization.class);var links=mock(DiscussionLinks.class);
        var actor=new ChatIdentity("https://identity.example.test","tenant","alice");var draft=UUID.randomUUID();var work=UUID.randomUUID();
        var item=new DiscussionLinks.WorkItem("project",work);var source=new DiscussionLinks.Source("room",List.of("m1"));
        when(gateway.completedDraft(actor,"project",draft)).thenReturn(Optional.of(new DevFlowWorkItemAuthorization.CompletedDraft(work,"room",List.of("m1"))));
        when(links.link(actor,item,source)).thenReturn(true,false);
        var mvc=MockMvcBuilders.standaloneSetup(new DiscussionDraftCompletionController(gateway,links)).build();
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://identity.example.test").subject("alice").audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var path="/api/discussion-draft-handoffs/"+draft+"/complete";var body="{\"projectId\":\"project\"}";
        mvc.perform(post(path).principal(auth).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.workItemId").value(work.toString())).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(post(path).principal(auth).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());
        reset(links);when(gateway.completedDraft(actor,"project",draft)).thenReturn(Optional.empty());
        mvc.perform(post(path).principal(auth).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound());verifyNoInteractions(links);
    }
}
