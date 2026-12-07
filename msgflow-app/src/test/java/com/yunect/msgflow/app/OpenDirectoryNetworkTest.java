package com.yunect.msgflow.app;

import java.net.URI;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Calls msgFlow's proxy against a separately running DevFlow HTTP test server. */
@EnabledIfSystemProperty(named="msgflow.directory-network-test",matches="true")
class OpenDirectoryNetworkTest {
 @Test void currentUserCanDiscoverOnlyPermittedDevFlowDirectory() throws Exception {
  var meta=tools.jackson.databind.json.JsonMapper.shared().readTree(Files.readString(Path.of(System.getenv("DEVFLOW_DIRECTORY_TEST_DIR"),"ready.json")));
  var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(new RestTemplate());
  var lookup=new DevFlowApiKeyLookup(URI.create(meta.get("origin").asString()),transport);
  var proxy=new DevFlowApiKeyLookupController(lookup,"https://devflow.example.test");
  var now=Instant.now();var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://msgflow.local")
    .subject("alice").claim("client_id","local-client").claim("tenant_id","chat-team").claim("sid","local-session").audience(List.of("msgflow"))
    .issuedAt(now).expiresAt(now.plusSeconds(300)).build();
  var actor=new JwtAuthenticationToken(jwt,List.of());String key=meta.get("key").asString();
  var identity=proxy.identity(actor,key);
  assertEquals(HttpStatus.OK,identity.getStatusCode());assertEquals("directory-user",identity.getBody().username());
  assertEquals(java.util.Set.of("work-items:read"),identity.getBody().scopes());
  assertEquals(HttpStatus.FORBIDDEN,proxy.identity(null,key).getStatusCode());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.identity(actor,"dfk_"+"x".repeat(43)).getStatusCode());
  var createId=java.util.UUID.randomUUID();var create=new DevFlowApiKeyLookupController.CreateQuery("directory-team","demo",createId,"网络创建任务","TASK");
  String writeKey=meta.get("writeKey").asString();
  assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.create(actor,key,create).getStatusCode());
  assertEquals(createId,proxy.create(actor,writeKey,create).getBody().id());
  assertEquals(createId,proxy.create(actor,writeKey,create).getBody().id());
  assertEquals(HttpStatus.CONFLICT,proxy.create(actor,writeKey,new DevFlowApiKeyLookupController.CreateQuery("directory-team","demo",createId,"变更内容","TASK")).getStatusCode());
  var requirementId=java.util.UUID.randomUUID();var requirement=new DevFlowApiKeyLookupController.RequirementCreateQuery("directory-team","demo",requirementId,"网络创建需求","描述");
  String requirementWriter=meta.get("requirementWriteKey").asString();assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.createRequirement(actor,key,requirement).getStatusCode());
  assertEquals(requirementId,proxy.createRequirement(actor,requirementWriter,requirement).getBody().id());assertEquals(requirementId,proxy.createRequirement(actor,requirementWriter,requirement).getBody().id());
  assertEquals(HttpStatus.CONFLICT,proxy.createRequirement(actor,requirementWriter,new DevFlowApiKeyLookupController.RequirementCreateQuery("directory-team","demo",requirementId,"变更内容","描述")).getStatusCode());
  assertEquals(HttpStatus.FORBIDDEN,proxy.createRequirement(null,requirementWriter,requirement).getStatusCode());
  var links=mock(com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks.class);
  var discussion=new DevFlowRequirementDiscussionController(lookup,links,"https://devflow.example.test");
  var chatActor=new com.yunect.msgflow.core.api.ChatIdentity("https://msgflow.local","chat-team","alice");
  var target=new com.yunect.msgflow.workflow.api.ExternalObjectDiscussionLinks.Target("https://devflow.example.test","directory-team","demo","REQUIREMENT",requirementId);
  var source=new com.yunect.msgflow.workflow.api.DiscussionLinks.Source("room",List.of("message"));
  var link=new DevFlowRequirementDiscussionController.Link("directory-team","demo",requirementId,"room",List.of("message"));
  when(links.link(chatActor,target,source)).thenReturn(true);when(links.source(chatActor,target)).thenReturn(java.util.Optional.of(source));
  assertEquals(HttpStatus.NO_CONTENT,discussion.link(actor,requirementWriter,link).getStatusCode());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,discussion.link(actor,meta.get("requirementReadKey").asString(),link).getStatusCode());
  var query=new DevFlowRequirementDiscussionController.Query("directory-team","demo",requirementId);
  assertEquals(source,discussion.read(actor,meta.get("requirementReadKey").asString(),query).getBody());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,discussion.read(actor,requirementWriter,query).getStatusCode());
  assertEquals(HttpStatus.FORBIDDEN,discussion.read(null,meta.get("requirementReadKey").asString(),query).getStatusCode());
  var tenants=proxy.tenants(actor,key,new DevFlowApiKeyLookupController.DirectoryQuery(null,null));
  assertEquals(HttpStatus.OK,tenants.getStatusCode());assertEquals("directory-team",tenants.getBody().items().getFirst().id());
  var projects=proxy.projects(actor,key,new DevFlowApiKeyLookupController.DirectoryQuery("directory-team",null));
  assertEquals(HttpStatus.OK,projects.getStatusCode());assertEquals("demo",projects.getBody().items().getFirst().id());
  var caseQuery=new DevFlowApiKeyLookupController.CaseQuery("directory-team","demo","CASE-1",null);
  var cases=proxy.searchTestCases(actor,meta.get("caseKey").asString(),caseQuery);
  assertEquals(HttpStatus.OK,cases.getStatusCode());assertEquals(meta.get("caseId").asString(),cases.getBody().items().getFirst().id().toString());assertEquals("CASE-00001",cases.getBody().items().getFirst().code());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.searchTestCases(actor,key,caseQuery).getStatusCode());
  assertEquals(HttpStatus.FORBIDDEN,proxy.searchTestCases(null,meta.get("caseKey").asString(),caseQuery).getStatusCode());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.projects(actor,key,new DevFlowApiKeyLookupController.DirectoryQuery("other",null)).getStatusCode());
  assertEquals(HttpStatus.FAILED_DEPENDENCY,proxy.tenants(actor,"dfk_"+"x".repeat(43),new DevFlowApiKeyLookupController.DirectoryQuery(null,null)).getStatusCode());
  assertEquals(HttpStatus.FORBIDDEN,proxy.tenants(null,key,new DevFlowApiKeyLookupController.DirectoryQuery(null,null)).getStatusCode());
 }
}
