package com.yunect.msgflow.app;

import com.nimbusds.jose.*;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.*;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.*;
import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import java.net.URI;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class DevFlowWorkItemAuthorizationTest {
    private static final URI ISSUER=URI.create("https://identity.example.test");
    private static final URI JWKS=ISSUER.resolve("/jwks"), INTROSPECT=ISSUER.resolve("/introspect"), DEVFLOW=URI.create("https://devflow.example.test");
    private static final UUID ITEM=UUID.fromString("48ce90ea-6206-46a6-b00a-a2c7356a9046");
    private static final ChatIdentity ACTOR=new ChatIdentity(ISSUER.toString(),"tenant","alice");
    @Test void cardDetailsAreReadWithCurrentEmployeeAndFailClosed() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        var item=new DiscussionLinks.WorkItem("project",ITEM);
        String endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM;
        String response="{\"success\":true,\"result\":{\"id\":{\"value\":\""+ITEM+"\"},\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"project\"},\"title\":\"重要事项\",\"type\":\"TASK\"}}";
        server.expect(requestTo(endpoint)).andExpect(header("Authorization","Bearer "+raw)).andRespond(withSuccess(response,MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(endpoint)).andRespond(withServerError());
        server.expect(requestTo(endpoint)).andRespond(withSuccess(response.replace("tenant\"}","other\"}"),MediaType.APPLICATION_JSON));
        assertEquals("重要事项",gateway.read(ACTOR,item).orElseThrow().title());
        assertTrue(gateway.read(ACTOR,item).isEmpty());
        assertThrows(IllegalStateException.class,()->gateway.read(ACTOR,item));
        assertThrows(IllegalStateException.class,()->gateway.read(ACTOR,item));server.verify();
    }
    @Test void checksAudienceActiveSessionIdentityAndDevFlowPermission() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        var active=new java.util.concurrent.atomic.AtomicBoolean(true);
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(request->withSuccess(active.get()?"{\"active\":true,\"sub\":\"alice\"}":"{\"active\":false}",MediaType.APPLICATION_JSON).createResponse(request));
        var devRest=new RestTemplate();var dev=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        var token=new AtomicReference<>(token(key,"alice","tenant","devflow-api",true));
        var permission=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,token::get);
        var item=new DiscussionLinks.WorkItem("project",ITEM);
        String endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM+"/discussion-access";
        dev.expect(manyTimes(),requestTo(endpoint)).andExpect(method(HttpMethod.GET)).andExpect(header("Authorization","Bearer "+token.get()))
            .andRespond(withSuccess("{\"canRead\":true,\"canLink\":false}",MediaType.APPLICATION_JSON));
        assertTrue(permission.canRead(ACTOR,item));assertFalse(permission.canLink(ACTOR,item));
        assertThrows(IllegalArgumentException.class,()->permission.canRead(ACTOR,new DiscussionLinks.WorkItem("..",ITEM)));
        assertThrows(IllegalArgumentException.class,()->permission.canRead(ACTOR,new DiscussionLinks.WorkItem("../admin",ITEM)));
        token.set(token(key,"alice","other","devflow-api",true));assertFalse(permission.canRead(ACTOR,item));
        token.set(token(key,"bob","tenant","devflow-api",true));assertFalse(permission.canRead(ACTOR,item));
        token.set(token(key,"alice","tenant","msgflow-api",true));assertFalse(permission.canRead(ACTOR,item));
        token.set(token(key,"alice","tenant","devflow-api",false));assertFalse(permission.canRead(ACTOR,item));
        token.set(token(key,"alice","tenant","devflow-api",true));active.set(false);assertFalse(permission.canRead(ACTOR,item));
        dev.verify();
    }
    @Test void rejectsUntrustedOriginsAndNeverIncludesTokensInErrors() throws Exception {
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new RestTemplate());
        assertThrows(IllegalArgumentException.class,()->new DevFlowWorkItemAuthorization(ISSUER,"devflow",JWKS,INTROSPECT,"id","secret",transport,URI.create("https://devflow.example.test/path"),transport,()->"x"));
        assertThrows(IllegalArgumentException.class,()->new DevFlowWorkItemAuthorization(ISSUER,"devflow",JWKS,INTROSPECT,"id","secret",transport,URI.create("https://user@devflow.example.test"),transport,()->"x"));
    }
    @Test void deniedAndUnavailableResponsesFailClosedWithoutExposingCredentials() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var permission=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        var item=new DiscussionLinks.WorkItem("project",ITEM);
        String endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items/"+ITEM+"/discussion-access";
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(endpoint)).andRespond(withServerError());
        server.expect(requestTo(endpoint)).andRespond(withSuccess("{\"canRead\":true}",MediaType.APPLICATION_JSON));
        assertFalse(permission.canRead(ACTOR,item));
        var unavailable=assertThrows(IllegalStateException.class,()->permission.canRead(ACTOR,item));
        assertFalse(unavailable.toString().contains(raw));assertNull(unavailable.getCause());
        assertThrows(IllegalStateException.class,()->permission.canRead(ACTOR,item));server.verify();
    }
    @Test void createsOnlyWithAnIndependentlyVerifiedEmployeeTokenAndValidReceipt() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        var item=new DiscussionLinks.WorkItem("project",ITEM);var endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/work-items";
        String receipt="{\"success\":true,\"result\":{\"id\":{\"value\":\""+ITEM+"\"},\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"project\"},\"type\":\"TASK\"}}";
        server.expect(requestTo(endpoint)).andExpect(method(HttpMethod.POST)).andExpect(header("Authorization","Bearer "+raw))
            .andExpect(content().json("{\"id\":\""+ITEM+"\",\"title\":\"确认接口\",\"type\":\"TASK\"}"))
            .andRespond(withSuccess(receipt,MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        server.expect(requestTo(endpoint)).andRespond(withSuccess("{\"success\":false}",MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.CONFLICT));
        gateway.create(ACTOR,item,"确认接口","TASK");
        assertThrows(com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException.class,()->gateway.create(ACTOR,item,"确认接口","TASK"));
        assertThrows(IllegalStateException.class,()->gateway.create(ACTOR,item,"确认接口","TASK"));
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionCreationConflictException.class,()->gateway.create(ACTOR,item,"确认接口","TASK"));server.verify();
    }
    @Test void listsOnlyProjectsWhereCurrentEmployeeMayCreate() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        var active=new java.util.concurrent.atomic.AtomicBoolean(true);
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(request->withSuccess(active.get()?"{\"active\":true,\"sub\":\"alice\"}":"{\"active\":false}",MediaType.APPLICATION_JSON).createResponse(request));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        server.expect(requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/page?limit=20")).andExpect(header("Authorization","Bearer "+raw))
            .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"allowed\"},\"name\":\"研发\"},{\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"read-only\"},\"name\":\"只读\"},{\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"create-only\"},\"name\":\"不可写说明\"}],\"nextCursor\":\"next\"}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/allowed/my-permissions"))
            .andRespond(withSuccess("{\"success\":true,\"result\":[\"VIEW\",\"CREATE_WORK_ITEM\",\"UPDATE_WORK_ITEM\"]}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/read-only/my-permissions"))
            .andRespond(withSuccess("{\"success\":true,\"result\":[\"VIEW\"]}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/create-only/my-permissions"))
            .andRespond(withSuccess("{\"success\":true,\"result\":[\"VIEW\",\"CREATE_WORK_ITEM\"]}",MediaType.APPLICATION_JSON));
        var page=gateway.creatableProjects(ACTOR,null);
        assertEquals(java.util.List.of(new DevFlowWorkItemAuthorization.ProjectChoice("allowed","研发")),page.items());
        assertEquals("next",page.nextCursor());server.verify();
        active.set(false);
        assertThrows(com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException.class,()->gateway.creatableProjects(ACTOR,null));
    }
    @Test void projectChoicesRejectCrossTenantAndMalformedPermissionResponses() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        String page="https://devflow.example.test/api/v1/tenants/tenant/projects/page?limit=20";
        server.expect(requestTo(page)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"project\":{\"tenantId\":{\"value\":\"other\"},\"localId\":\"p\"},\"name\":\"名称\"}]}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo(page)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"p\"},\"name\":\"名称\"}]}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/v1/tenants/tenant/projects/p/my-permissions")).andRespond(withSuccess("{\"success\":true}",MediaType.APPLICATION_JSON));
        assertThrows(IllegalStateException.class,()->gateway.creatableProjects(ACTOR,null));
        assertThrows(IllegalStateException.class,()->gateway.creatableProjects(ACTOR,null));
        assertThrows(IllegalArgumentException.class,()->gateway.creatableProjects(ACTOR,"bad\nvalue"));server.verify();
    }
    @Test void sendsDraftWithCurrentVerifiedEmployeeTokenAndStableIdentifier() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();
        var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        var active=new java.util.concurrent.atomic.AtomicBoolean(true);
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(request->withSuccess(active.get()?"{\"active\":true,\"sub\":\"alice\"}":"{\"active\":false}",MediaType.APPLICATION_JSON).createResponse(request));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);
        var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);
        var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        var endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+ITEM;
        server.expect(requestTo(endpoint)).andExpect(method(HttpMethod.PUT)).andExpect(header("Authorization","Bearer "+raw))
            .andExpect(content().json("{\"text\":\"整理后的内容\",\"conversationId\":\"room\",\"messageIds\":[\"m1\",\"m2\"]}"))
            .andRespond(withNoContent());
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.FORBIDDEN));
        gateway.sendDraft(ACTOR,ITEM,"project","整理后的内容","room",java.util.List.of("m1","m2"));
        assertThrows(com.yunect.msgflow.workflow.api.DiscussionCreationConflictException.class,()->gateway.sendDraft(ACTOR,ITEM,"project","其他","room",java.util.List.of("m1")));
        assertThrows(com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException.class,()->gateway.sendDraft(ACTOR,ITEM,"project","x","room",java.util.List.of("m1")));
        active.set(false);assertThrows(com.yunect.msgflow.workflow.api.WorkItemCreationDeniedException.class,()->gateway.sendDraft(ACTOR,ITEM,"project","x","room",java.util.List.of("m1")));server.verify();
    }
    @Test void readsOnlyVerifiedCompletionWithoutChatContents() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();
        var identityTransport=mock(TrustedOidcTransport.class);when(identityTransport.restTemplate()).thenReturn(identityRest);var devTransport=mock(TrustedOidcTransport.class);when(devTransport.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",identityTransport,DEVFLOW,devTransport,()->raw);
        var endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+ITEM+"/completion";
        server.expect(requestTo(endpoint)).andExpect(method(HttpMethod.GET)).andExpect(header("Authorization","Bearer "+raw))
            .andRespond(withSuccess("{\"workItemId\":\""+ITEM+"\",\"conversationId\":\"room\",\"messageIds\":[\"m1\",\"m2\"]}",MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(endpoint)).andRespond(withSuccess("{\"workItemId\":\""+ITEM+"\",\"conversationId\":\"room\",\"messageIds\":[\"m1\",\"m1\"]}",MediaType.APPLICATION_JSON));
        var result=gateway.completedDraft(ACTOR,"project",ITEM).orElseThrow();
        assertEquals(ITEM,result.workItemId());assertEquals("room",result.conversationId());assertEquals(java.util.List.of("m1","m2"),result.messageIds());
        assertTrue(gateway.completedDraft(ACTOR,"project",ITEM).isEmpty());
        assertThrows(IllegalStateException.class,()->gateway.completedDraft(ACTOR,"project",ITEM));server.verify();
    }
    @Test void recoversOnlyAnOwnedDraftWithMatchingProjectAndNoContentExposure() throws Exception {
        var key=new RSAKeyGenerator(2048).keyID("key").generate();var identityRest=new RestTemplate();var identity=MockRestServiceServer.bindTo(identityRest).build();
        identity.expect(manyTimes(),requestTo(JWKS)).andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(),MediaType.APPLICATION_JSON));
        identity.expect(manyTimes(),requestTo(INTROSPECT)).andRespond(withSuccess("{\"active\":true,\"sub\":\"alice\"}",MediaType.APPLICATION_JSON));
        var devRest=new RestTemplate();var server=MockRestServiceServer.bindTo(devRest).build();var it=mock(TrustedOidcTransport.class);when(it.restTemplate()).thenReturn(identityRest);var dt=mock(TrustedOidcTransport.class);when(dt.restTemplate()).thenReturn(devRest);
        String raw=token(key,"alice","tenant","devflow-api",true);var gateway=new DevFlowWorkItemAuthorization(ISSUER,"devflow-api",JWKS,INTROSPECT,"service","secret",it,DEVFLOW,dt,()->raw);
        var endpoint="https://devflow.example.test/api/v1/tenants/tenant/projects/project/discussion-drafts/"+ITEM;
        String body="{\"id\":\""+ITEM+"\",\"project\":{\"tenantId\":{\"value\":\"tenant\"},\"localId\":\"project\"},\"text\":\"private content\",\"conversationId\":\"room\",\"messageIds\":[\"m1\"],\"expiresAt\":\"2026-12-03T00:00:00Z\"}";
        server.expect(requestTo(endpoint)).andExpect(method(HttpMethod.GET)).andExpect(header("Authorization","Bearer "+raw)).andRespond(withSuccess(body,MediaType.APPLICATION_JSON));
        server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.NOT_FOUND));
        server.expect(requestTo(endpoint)).andRespond(withSuccess(body.replace("\"localId\":\"project\"","\"localId\":\"other\""),MediaType.APPLICATION_JSON));
        var result=gateway.findDraft(ACTOR,"project",ITEM).orElseThrow();assertEquals("room",result.conversationId());assertEquals(java.util.List.of("m1"),result.messageIds());assertFalse(result.toString().contains("private content"));
        assertTrue(gateway.findDraft(ACTOR,"project",ITEM).isEmpty());assertThrows(IllegalStateException.class,()->gateway.findDraft(ACTOR,"project",ITEM));server.verify();
    }
    private static String token(RSAKey key,String subject,String tenant,String audience,boolean session)throws Exception {
        var now=Instant.now();var claims=new JWTClaimsSet.Builder().issuer(ISSUER.toString()).subject(subject).audience(audience).claim("client_id","devflow-desktop").claim("tenant_id",tenant).jwtID(UUID.randomUUID().toString()).issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(120)));
        if(session)claims.claim("sid","session");var jwt=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID(key.getKeyID()).build(),claims.build());jwt.sign(new RSASSASigner(key));return jwt.serialize();
    }
}
