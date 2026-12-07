package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DiscussionProjectControllerTest {
    @Test void projectChoicesAreAvailableForHandoffWithoutDirectCreation() {
        var runner=new org.springframework.boot.test.context.runner.ApplicationContextRunner()
            .withUserConfiguration(DiscussionProjectController.class)
            .withBean(DevFlowWorkItemAuthorization.class,()->mock(DevFlowWorkItemAuthorization.class));
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true","msgflow.devflow.authorization.enabled=true")
            .run(context->org.assertj.core.api.Assertions.assertThat(context).hasSingleBean(DiscussionProjectController.class));
        runner.withPropertyValues("msgflow.modules.workflow.creation.enabled=true","msgflow.devflow.authorization.enabled=true")
            .run(context->org.assertj.core.api.Assertions.assertThat(context).hasSingleBean(DiscussionProjectController.class));
        runner.withPropertyValues("msgflow.modules.workflow.handoff.enabled=true")
            .run(context->org.assertj.core.api.Assertions.assertThat(context).doesNotHaveBean(DiscussionProjectController.class));
        runner.withPropertyValues("msgflow.devflow.authorization.enabled=true")
            .run(context->org.assertj.core.api.Assertions.assertThat(context).doesNotHaveBean(DiscussionProjectController.class));
    }
    @Test void exposesOnlyAuthorizedChoicesAndDoesNotCacheThem() throws Exception {
        var gateway=mock(DevFlowWorkItemAuthorization.class);
        var actor=new ChatIdentity("https://identity.example.test","tenant","alice");
        when(gateway.creatableProjects(actor,null)).thenReturn(new DevFlowWorkItemAuthorization.ProjectChoices(List.of(new DevFlowWorkItemAuthorization.ProjectChoice("p","研发")),null));
        var mvc=MockMvcBuilders.standaloneSetup(new DiscussionProjectController(gateway)).build();
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://identity.example.test").subject("alice").audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        var auth=new JwtAuthenticationToken(jwt,List.of());
        mvc.perform(get("/api/discussion-projects").principal(auth)).andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value("p")).andExpect(header().string("Cache-Control",org.hamcrest.Matchers.containsString("no-store")));
        when(gateway.creatableProjects(actor,null)).thenThrow(new WorkItemCreationDeniedException());
        mvc.perform(get("/api/discussion-projects").principal(auth)).andExpect(status().isForbidden()).andExpect(content().string(""));
        doThrow(new IllegalStateException("unavailable")).when(gateway).creatableProjects(actor,null);
        mvc.perform(get("/api/discussion-projects").principal(auth)).andExpect(status().isServiceUnavailable()).andExpect(content().string(""));
    }
}
