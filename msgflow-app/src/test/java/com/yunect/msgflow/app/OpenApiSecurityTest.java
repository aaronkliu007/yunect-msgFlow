package com.yunect.msgflow.app;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class OpenApiSecurityTest {
    AnnotationConfigWebApplicationContext context;MockMvc mvc;
    @TestConfiguration @Profile("open-api-test") @EnableWebMvc @Import({OpenApiSecurityConfiguration.class,OpenApiCapabilityController.class})
    static class Config { }
    @BeforeEach void setup(){context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());context.getEnvironment().setActiveProfiles("open-api-test");
        String hash=new Pbkdf2PasswordHasher().hash("test-key-1234567890".toCharArray());
        context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("test",java.util.Map.of("msgflow.openapi.enabled","true","msgflow.openapi.key-hash",hash,"msgflow.openapi.client-id","devflow","msgflow.openapi.tenant-id","chat-tenant")));
        context.register(Config.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();}
    @AfterEach void close(){context.close();}
    @Test void requiresSecureRequestAndValidProductKey() throws Exception {
        mvc.perform(get("/open-api/v1/capabilities").secure(true)).andExpect(status().isUnauthorized());
        mvc.perform(get("/open-api/v1/capabilities").secure(true).header("X-API-Key","wrong-key-123456" )).andExpect(status().isUnauthorized());
        mvc.perform(get("/open-api/v1/capabilities").header("X-API-Key","test-key-1234567890")).andExpect(status().isUnauthorized());
        mvc.perform(get("/open-api/v1/capabilities").secure(true).header("X-API-Key","test-key-1234567890"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.clientId").value("devflow"))
            .andExpect(jsonPath("$.tenantId").value("chat-tenant"));
    }
}
