package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.*;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DiscussionDraftHandoffControllerTest {
    @Test void recoveryReturnsOnlyAuthorizedLocatorAndRechecksSource() throws Exception {
        var drafts=mock(DiscussionDrafts.class);var gateway=mock(DevFlowWorkItemAuthorization.class);
        var actor=new ChatIdentity("https://identity.example.test","tenant","alice");var id=UUID.randomUUID();var ids=List.of("m1");
        when(gateway.findDraft(actor,"project",id)).thenReturn(Optional.of(new DevFlowWorkItemAuthorization.StoredDraft("room",ids)));
        doReturn(new DiscussionDrafts.Draft("room",List.of(new DiscussionDrafts.Source("m1","secret")),"secret")).when(drafts).prepare(actor,"room",ids);
        var mvc=MockMvcBuilders.standaloneSetup(new DiscussionDraftHandoffController(drafts,gateway,new DraftHandoffLink("https://devflow.example.test"))).build();
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://identity.example.test").subject("alice").audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var auth=new JwtAuthenticationToken(jwt,List.of());
        mvc.perform(get("/api/discussion-draft-handoffs/"+id).param("projectId","project").principal(auth)).andExpect(status().isOk())
            .andExpect(jsonPath("$.draftId").value(id.toString())).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))))
            .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        when(drafts.prepare(actor,"room",ids)).thenThrow(new SelectionUnavailableException());
        mvc.perform(get("/api/discussion-draft-handoffs/"+id).param("projectId","project").principal(auth)).andExpect(status().isNotFound());
        when(gateway.findDraft(actor,"project",id)).thenReturn(Optional.empty());
        mvc.perform(get("/api/discussion-draft-handoffs/"+id).param("projectId","project").principal(auth)).andExpect(status().isNotFound());
        when(gateway.completedDraft(actor,"project",id)).thenReturn(Optional.of(new DevFlowWorkItemAuthorization.CompletedDraft(UUID.randomUUID(),"room",ids)));
        doReturn(new DiscussionDrafts.Draft("room",List.of(new DiscussionDrafts.Source("m1","secret")),"secret")).when(drafts).prepare(actor,"room",ids);
        mvc.perform(get("/api/discussion-draft-handoffs/"+id).param("projectId","project").principal(auth)).andExpect(status().isOk());
    }
    @Test void rechecksAllSourceMessagesBeforeSendingAndNeverReturnsTheirContents() throws Exception {
        var drafts=mock(DiscussionDrafts.class);var gateway=mock(DevFlowWorkItemAuthorization.class);
        var actor=new ChatIdentity("https://identity.example.test","tenant","alice");var id=UUID.randomUUID();var ids=List.of("m1","m2");
        when(drafts.prepare(actor,"room",ids)).thenReturn(new DiscussionDrafts.Draft("room",List.of(new DiscussionDrafts.Source("m1","secret"),new DiscussionDrafts.Source("m2","other")),"secret\nother"));
        var mvc=MockMvcBuilders.standaloneSetup(new DiscussionDraftHandoffController(drafts,gateway,new DraftHandoffLink("https://devflow.example.test"))).build();
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://identity.example.test").subject("alice").audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var auth=new JwtAuthenticationToken(jwt,List.of());
        String body="{\"draftId\":\""+id+"\",\"projectId\":\"project\",\"conversationId\":\"room\",\"messageIds\":[\"m1\",\"m2\"],\"text\":\"用户整理\"}";
        mvc.perform(post("/api/discussion-draft-handoffs").principal(auth).contentType(MediaType.APPLICATION_JSON).content(body))
          .andExpect(status().isOk()).andExpect(jsonPath("$.draftId").value(id.toString())).andExpect(jsonPath("$.url").value("https://devflow.example.test/#/discussion-draft?tenant=tenant&project=project&id="+id)).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("secret"))))
          .andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        verify(gateway).sendDraft(actor,id,"project","用户整理","room",ids);
        reset(gateway);when(drafts.prepare(actor,"room",ids)).thenThrow(new SelectionUnavailableException());
        mvc.perform(post("/api/discussion-draft-handoffs").principal(auth).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isNotFound()).andExpect(content().string(""));
        verifyNoInteractions(gateway);
    }
}
