package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;

class DirectoryAdministrationConfigurationTest {
    @AfterEach void clear(){SecurityContextHolder.clearContext();}
    @Test void onlyExplicitlyConfiguredAuthenticatedIdentityCanManageItsTenant() throws Exception {
        var config=new DirectoryAdministrationConfiguration();
        var ds=new org.h2.jdbcx.JdbcDataSource();ds.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=ds.getConnection();var in=getClass().getResourceAsStream("/db/core/V3__employee_directory.sql")) {org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(in,java.nio.charset.StandardCharsets.UTF_8));}
        var authorization=config.directoryAdministrators(ds,new MockEnvironment().withProperty("msgflow.directory.administrators","tenant:admin;other:another"));
        var admin=new ChatIdentity("https://id.test","tenant","admin");
        assertFalse(authorization.canManage(admin));
        SecurityContextHolder.getContext().setAuthentication(authentication("admin","tenant"));
        assertTrue(authorization.canManage(admin));assertFalse(authorization.canManage(new ChatIdentity("https://id.test","other","admin")));
        assertFalse(authorization.canManage(new ChatIdentity("https://other.test","tenant","admin")));
        SecurityContextHolder.getContext().setAuthentication(authentication("member","tenant"));assertFalse(authorization.canManage(admin));
        assertThrows(IllegalArgumentException.class,()->config.directoryAdministrators(ds,new MockEnvironment().withProperty("msgflow.directory.administrators","tenant:admin;bad")));
        assertThrows(IllegalStateException.class,()->config.directoryAdministrators(ds,new MockEnvironment()));
    }
    private JwtAuthenticationToken authentication(String subject,String tenant) {
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject(subject).audience(List.of("msgflow-api"))
            .claim("client_id","desktop").claim("tenant_id",tenant).claim("sid","session").build();
        return new JwtAuthenticationToken(jwt,List.of());
    }
}
