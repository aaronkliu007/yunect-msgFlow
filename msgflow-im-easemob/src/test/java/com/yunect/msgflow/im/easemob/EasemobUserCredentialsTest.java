package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.net.URI;
import java.time.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class EasemobUserCredentialsTest {
    private final ChatIdentity alice=new ChatIdentity("https://identity.test","tenant","alice");
    private final URI origin=URI.create("https://im.example.test");
    private final Clock clock=Clock.fixed(Instant.parse("2026-12-02T00:00:00Z"),ZoneOffset.UTC);
    private final String user="m0123456789abcdef0123456789abcdef";
    @Test void createsAccountAndReturnsOnlyVerifiedShortLivedUserCredential() {
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        var mapping=mock(JdbcEasemobAccountMapping.class);when(mapping.forEndpoint(any())).thenReturn(true);when(mapping.reserve(alice)).thenReturn(user);
        when(mapping.find(alice)).thenReturn(Optional.empty(),Optional.of(user));
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/token")).andExpect(header("Authorization","Bearer app-token"))
            .andExpect(content().json("{\"grant_type\":\"inherit\",\"username\":\""+user+"\",\"autoCreateUser\":true,\"ttl\":600}",true))
            .andRespond(withSuccess("{\"access_token\":\"user-token\",\"expires_in\":590,\"user\":{\"username\":\""+user+"\",\"activated\":true}}",MediaType.APPLICATION_JSON));
        var appToken=new EasemobAppToken(origin,"org","app","client","secret",network,clock);
        var service=new EasemobUserCredentials(origin,"org","app",network,appToken,mapping,clock);
        var credential=service.issue(alice);assertEquals("org#app",credential.appKey());assertEquals(user,credential.userId());
        assertEquals("user-token",credential.token());assertEquals(clock.instant().plusSeconds(590),credential.expiresAt());
        assertFalse(credential.toString().contains("user-token"));verify(mapping).confirmRegistered(alice,user);server.verify();
    }
    @Test void rejectsWrongUserAndNeverMarksTheMappingRegistered() {
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        var mapping=mock(JdbcEasemobAccountMapping.class);when(mapping.forEndpoint(any())).thenReturn(true);when(mapping.reserve(alice)).thenReturn(user);when(mapping.find(alice)).thenReturn(Optional.empty());
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"private-token\",\"expires_in\":590,\"user\":{\"username\":\"other\",\"activated\":true}}",MediaType.APPLICATION_JSON));
        var appToken=new EasemobAppToken(origin,"org","app","client","secret",network,clock);
        var service=new EasemobUserCredentials(origin,"org","app",network,appToken,mapping,clock);
        var failure=assertThrows(IllegalStateException.class,()->service.issue(alice));assertFalse(failure.toString().contains("private-token"));assertNull(failure.getCause());
        verify(mapping,never()).confirmRegistered(any(),anyString());server.verify();
    }
    @Test void disabledEmployeeDoesNotReceiveTokenEvenWhenSupplierSucceeded() {
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        var mapping=mock(JdbcEasemobAccountMapping.class);when(mapping.forEndpoint(any())).thenReturn(true);when(mapping.reserve(alice)).thenReturn(user);when(mapping.find(alice)).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("disabled")).when(mapping).confirmRegistered(alice,user);
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"user-token\",\"expires_in\":590,\"user\":{\"username\":\""+user+"\",\"activated\":true}}",MediaType.APPLICATION_JSON));
        var appToken=new EasemobAppToken(origin,"org","app","client","secret",network,clock);
        assertThrows(IllegalStateException.class,()->new EasemobUserCredentials(origin,"org","app",network,appToken,mapping,clock).issue(alice));server.verify();
    }
    @Test void existingUserDoesNotAutoCreateAndUnboundedExpiryIsRejected() {
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        var mapping=mock(JdbcEasemobAccountMapping.class);when(mapping.forEndpoint(any())).thenReturn(true);when(mapping.reserve(alice)).thenReturn(user);when(mapping.find(alice)).thenReturn(Optional.of(user));
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/token"))
            .andExpect(content().json("{\"grant_type\":\"inherit\",\"username\":\""+user+"\",\"autoCreateUser\":false,\"ttl\":600}",true))
            .andRespond(withSuccess("{\"access_token\":\"user-token\",\"expires_in\":0,\"user\":{\"username\":\""+user+"\",\"activated\":true}}",MediaType.APPLICATION_JSON));
        var appToken=new EasemobAppToken(origin,"org","app","client","secret",network,clock);
        assertThrows(IllegalStateException.class,()->new EasemobUserCredentials(origin,"org","app",network,appToken,mapping,clock).issue(alice));
        verify(mapping,never()).confirmRegistered(any(),anyString());server.verify();
    }
    @Test void rejectedManagerTokenIsInvalidatedWithoutImmediateRetry() {
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        var mapping=mock(JdbcEasemobAccountMapping.class);when(mapping.forEndpoint(any())).thenReturn(true);when(mapping.reserve(alice)).thenReturn(user);when(mapping.find(alice)).thenReturn(Optional.empty());
        var manager=mock(EasemobAppToken.class);when(manager.forEndpoint(any())).thenReturn(true);when(manager.get()).thenReturn("app-token");
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThrows(IllegalStateException.class,()->new EasemobUserCredentials(origin,"org","app",network,manager,mapping,clock).issue(alice));
        verify(manager).invalidate("app-token");verify(manager,times(1)).get();verify(mapping,never()).confirmRegistered(any(),anyString());server.verify();
    }
    @Test void realMappingBecomesDeliverableOnlyAfterVerifiedSupplierResponse() throws Exception {
        var db=new JdbcDataSource();db.setURL("jdbc:h2:mem:"+java.util.UUID.randomUUID()+";DB_CLOSE_DELAY=-1");
        try(var c=db.getConnection();var input=getClass().getResourceAsStream("/db/easemob/V1__account_mapping.sql")) {
            assertNotNull(input);org.h2.tools.RunScript.execute(c,new java.io.InputStreamReader(input,java.nio.charset.StandardCharsets.UTF_8));
        }
        var directory=mock(EmployeeDirectory.class);when(directory.active(alice)).thenReturn(true);
        var mapping=new JdbcEasemobAccountMapping(db,directory,origin,"org","app");var name=mapping.reserve(alice);assertTrue(mapping.find(alice).isEmpty());
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var network=mock(TrustedOidcTransport.class);when(network.restTemplate()).thenReturn(http);
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/token"))
            .andRespond(withSuccess("{\"access_token\":\"user-token\",\"expires_in\":590,\"user\":{\"username\":\""+name+"\",\"activated\":true}}",MediaType.APPLICATION_JSON));
        var appToken=new EasemobAppToken(origin,"org","app","client","secret",network,clock);
        assertEquals(name,new EasemobUserCredentials(origin,"org","app",network,appToken,mapping,clock).issue(alice).userId());
        assertEquals(Optional.of(name),mapping.find(alice));when(directory.active(alice)).thenReturn(false);assertTrue(mapping.find(alice).isEmpty());server.verify();
    }
}
