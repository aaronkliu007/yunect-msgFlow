package com.yunect.msgflow.app;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImCapabilityControllerTest {
    @Test void reportsEnabledOnlyWhenConfiguredAndBundleExistsForAuthenticatedEmployee(){
        var env=new MockEnvironment();var loader=mock(ResourceLoader.class);var resource=mock(Resource.class);
        when(loader.getResource("classpath:static/assets/easemob-refresh.js")).thenReturn(resource);
        var controller=new ImCapabilityController(env,loader);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice")
            .audience(List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());
        assertEquals(HttpStatus.FORBIDDEN,controller.capability(null).getStatusCode());
        assertEquals(Boolean.FALSE,controller.capability(auth).getBody().get("available"));
        env.setProperty("msgflow.im.credentials.enabled","true");
        assertEquals(Boolean.FALSE,controller.capability(auth).getBody().get("available"));
        when(resource.exists()).thenReturn(true);
        var result=controller.capability(auth);assertEquals(Boolean.TRUE,result.getBody().get("available"));assertTrue(result.getHeaders().getCacheControl().contains("no-store"));
    }
}
