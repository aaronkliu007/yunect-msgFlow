package com.yunect.msgflow.app;

import java.net.URI;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class DevFlowRequirementCreateTest {
 @Test void forwardsOnlyTheUsersKeyAndRejectsMismatchedResult(){
  var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
  var client=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
  var payload="{\"success\":true,\"result\":{\"id\":\""+id+"\",\"project\":{\"tenantId\":{\"value\":\"t\"},\"localId\":\"p\"},\"version\":1,\"title\":\"Need\",\"description\":\"Details\"}}";
  for(int i=0;i<2;i++)server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/requirements")).andExpect(method(org.springframework.http.HttpMethod.POST)).andExpect(header("X-API-Key",key)).andExpect(headerDoesNotExist("Authorization")).andExpect(content().json("{\"id\":\""+id+"\",\"title\":\"Need\",\"description\":\"Details\"}")).andRespond(withSuccess(i==0?payload:payload.replace("\"p\"","\"other\""),MediaType.APPLICATION_JSON));
  assertEquals(id,client.createRequirement(key,"t","p",id,"Need","Details").id());assertThrows(IllegalStateException.class,()->client.createRequirement(key,"t","p",id,"Need","Details"));assertThrows(IllegalArgumentException.class,()->client.createRequirement(key,"..","p",id,"Need","Details"));server.verify();
 }
 @Test void deniesUnauthenticatedMsgFlowUserBeforeCallingDevFlow(){var lookup=mock(DevFlowApiKeyLookup.class);var controller=new DevFlowApiKeyLookupController(lookup,"https://devflow.example.test");assertEquals(HttpStatus.FORBIDDEN,controller.createRequirement(null,"secret",new DevFlowApiKeyLookupController.RequirementCreateQuery("t","p",UUID.randomUUID(),"Need","Details")).getStatusCode());verifyNoInteractions(lookup);}
 @Test void mapsUpstreamAuthorizationAndConflictWithoutReturningDescription(){
  var jwt=org.springframework.security.oauth2.jwt.Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("alice").audience(java.util.List.of("msgflow-api")).claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
  var auth=new org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken(jwt,java.util.List.of());var lookup=mock(DevFlowApiKeyLookup.class);var controller=new DevFlowApiKeyLookupController(lookup,"https://devflow.example.test");var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);var query=new DevFlowApiKeyLookupController.RequirementCreateQuery("t","p",id,"Need","private details");
  var item=new DevFlowApiKeyLookup.CreatedRequirement(id,new DevFlowApiKeyLookup.ProjectRef(new DevFlowApiKeyLookup.IdValue("t"),"p"),1,"Need","private details");
  when(lookup.createRequirement(key,"t","p",id,"Need","private details")).thenReturn(item).thenThrow(org.springframework.web.client.HttpClientErrorException.create(HttpStatus.FORBIDDEN,"denied",org.springframework.http.HttpHeaders.EMPTY,null,null)).thenThrow(org.springframework.web.client.HttpClientErrorException.create(HttpStatus.CONFLICT,"conflict",org.springframework.http.HttpHeaders.EMPTY,null,null));
  var success=controller.createRequirement(auth,key,query);assertEquals(HttpStatus.OK,success.getStatusCode());assertEquals(id,success.getBody().id());assertTrue(success.getHeaders().getCacheControl().contains("no-store"));assertFalse(success.getBody().toString().contains("private details"));assertFalse(query.toString().contains("private details"));
  assertEquals(HttpStatus.FAILED_DEPENDENCY,controller.createRequirement(auth,key,query).getStatusCode());assertEquals(HttpStatus.CONFLICT,controller.createRequirement(auth,key,query).getStatusCode());
 }
}
