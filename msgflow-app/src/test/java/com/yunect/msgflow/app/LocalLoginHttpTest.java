package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountAuthentication;
import com.yunect.msgflow.identity.api.AccountSessionState;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.*;
import org.springframework.mock.web.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class LocalLoginHttpTest {
    AnnotationConfigWebApplicationContext context;MockMvc mvc;
    @org.springframework.boot.test.context.TestConfiguration @Profile("local-login-test") @EnableWebMvc @Import({LocalSecurityConfiguration.class,LocalLoginController.class,IdentityController.class})
    static class TestConfiguration {
        @Bean AccountAuthentication accountAuthentication(){return mock(AccountAuthentication.class);}
        @Bean AccountSessionState accountSessionState(){return mock(AccountSessionState.class);}
    }
    @BeforeEach void setup(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());
        context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("test",java.util.Map.of("msgflow.accounts.tenant-id","tenant")));
        context.getEnvironment().setActiveProfiles("local-login-test");context.register(TestConfiguration.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    @AfterEach void close(){context.close();}
    @Test void localLoginRequiresCsrfAndRechecksAccountState() throws Exception {
        var accounts=context.getBean(AccountAuthentication.class);var states=context.getBean(AccountSessionState.class);
        when(accounts.authenticate(eq("tenant"),eq("alice"),any())).thenReturn(Optional.of(new AccountAuthentication.AuthenticatedAccount("tenant","employee",4)));
        when(states.find("tenant","employee")).thenReturn(Optional.of(new AccountSessionState.State(true,4)));
        mvc.perform(post("/api/local-login").contentType("application/json").content("{\"username\":\"alice\",\"password\":\"test-password\"}")).andExpect(status().isForbidden());
        verifyNoInteractions(accounts);
        var login=mvc.perform(post("/api/local-login").with(csrf()).contentType("application/json").content("{\"username\":\"alice\",\"password\":\"test-password\"}"))
                .andExpect(status().isNoContent()).andReturn();
        var session=(MockHttpSession)login.getRequest().getSession(false);
        mvc.perform(get("/api/identity/me").session(session)).andExpect(status().isOk()).andExpect(jsonPath("$.subjectId").value("employee")).andExpect(jsonPath("$.issuer").value("https://msgflow.local"));
        when(states.find("tenant","employee")).thenReturn(Optional.of(new AccountSessionState.State(false,4)));
        mvc.perform(get("/api/identity/me").session(session)).andExpect(status().isUnauthorized());
    }
    @Test void browserCanUseCsrfCookieForLogin() throws Exception {
        when(context.getBean(AccountAuthentication.class).authenticate(eq("tenant"),eq("alice"),any())).thenReturn(Optional.of(new AccountAuthentication.AuthenticatedAccount("tenant","employee",4)));
        when(context.getBean(AccountSessionState.class).find("tenant","employee")).thenReturn(Optional.of(new AccountSessionState.State(true,4)));
        var result=mvc.perform(get("/api/csrf")).andExpect(status().isNoContent()).andReturn();
        var cookie=result.getResponse().getCookie("XSRF-TOKEN");org.junit.jupiter.api.Assertions.assertNotNull(cookie);
        mvc.perform(post("/api/local-login").cookie(cookie).header("X-CSRF-TOKEN",cookie.getValue()).contentType("application/json").content("{\"username\":\"alice\",\"password\":\"test-password\"}"))
            .andExpect(status().isNoContent());
    }
    @Test void wrongPasswordNeverCreatesAuthenticatedSession() throws Exception {
        when(context.getBean(AccountAuthentication.class).authenticate(anyString(),anyString(),any())).thenReturn(Optional.empty());
        var result=mvc.perform(post("/api/local-login").with(csrf()).contentType("application/json").content("{\"username\":\"alice\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized()).andReturn();
        var session=(MockHttpSession)result.getRequest().getSession(false);
        var request=get("/api/identity/me");if(session!=null)request.session(session);mvc.perform(request).andExpect(status().isUnauthorized());
    }
}


