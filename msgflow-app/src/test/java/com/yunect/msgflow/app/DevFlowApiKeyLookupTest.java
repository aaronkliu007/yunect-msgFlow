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

class DevFlowApiKeyLookupTest {
    @Test void publishesExistingDiscussionUsingOnlyTheCallerKey() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var id=UUID.randomUUID();var grant=UUID.randomUUID();var secret="grant1-"+UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        var input=new DevFlowApiKeyLookup.DiscussionPublication(grant,secret,id);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/msgflow-discussions/publish"))
          .andExpect(method(org.springframework.http.HttpMethod.POST)).andExpect(header("X-API-Key",key)).andExpect(headerDoesNotExist("Authorization"))
          .andExpect(content().json("{\"grantId\":\""+grant+"\",\"secret\":\""+secret+"\",\"workItemId\":\""+id+"\"}"))
          .andRespond(withStatus(HttpStatus.NO_CONTENT));
        lookup.publishDiscussion(key,"t","p",input);server.verify();assertFalse(input.toString().contains(secret));
    }
    @Test void confirmsDiscussionUsingUserKeyAndReturnsPendingWhenLinkIsIncomplete() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var id=UUID.randomUUID();var grant=UUID.randomUUID();var secret="grant1-"+UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        var input=new DevFlowApiKeyLookup.DiscussionConfirm(grant,secret,id,"Task","TASK","Context");
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/msgflow-discussions/confirm"))
          .andExpect(method(org.springframework.http.HttpMethod.POST)).andExpect(header("X-API-Key",key)).andExpect(headerDoesNotExist("Authorization"))
          .andExpect(content().json("{\"grantId\":\""+grant+"\",\"secret\":\""+secret+"\",\"workItemId\":\""+id+"\",\"title\":\"Task\",\"type\":\"TASK\",\"description\":\"Context\"}"))
          .andRespond(withSuccess("{\"workItemId\":\""+id+"\",\"state\":\"CREATED_PENDING\"}",MediaType.APPLICATION_JSON));
        assertEquals("CREATED_PENDING",lookup.confirmDiscussion(key,"t","p",input).state());server.verify();
        assertFalse(input.toString().contains(secret));
    }
    @Test void createsUsingCallerKeyAndRejectsMismatchedResponses() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        var payload="{\"success\":true,\"result\":{\"id\":{\"value\":\""+id+"\"},\"project\":{\"tenantId\":{\"value\":\"t\"},\"localId\":\"p\"},\"title\":\"Task\",\"type\":\"TASK\"}}";
        for(int i=0;i<2;i++)server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/work-items"))
            .andExpect(method(org.springframework.http.HttpMethod.POST)).andExpect(header("X-API-Key",key)).andExpect(headerDoesNotExist("Authorization"))
            .andExpect(content().json("{\"id\":\""+id+"\",\"title\":\"Task\",\"type\":\"TASK\"}"))
            .andRespond(withSuccess(i==0?payload:payload.replace("\"p\"","\"other\""),MediaType.APPLICATION_JSON));
        assertEquals(id,lookup.create(key,"t","p",id,"Task","TASK").id().value());
        assertThrows(IllegalStateException.class,()->lookup.create(key,"t","p",id,"Task","TASK"));
        assertThrows(IllegalArgumentException.class,()->lookup.create(key,"..","p",id,"Task","TASK"));server.verify();
    }
    @Test void readsTheOwnerAndScopesOfTheSuppliedApiKey() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/me")).andExpect(header("X-API-Key",key))
          .andRespond(withSuccess("{\"accountId\":\""+id+"\",\"username\":\"alice\",\"scopes\":[\"work-items:read\"]}",MediaType.APPLICATION_JSON));
        var identity=lookup.identity(key);assertEquals(id,identity.accountId());assertEquals("alice",identity.username());
        assertEquals(java.util.Set.of("work-items:read"),identity.scopes());server.verify();
    }
    @Test void rejectsRepeatedRequirementAndWorkItemCursors() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var cursor=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/requirements/search?q=1&after="+cursor))
          .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[],\"nextCursor\":\""+cursor+"\"}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/work-items/search?q=1&before="+cursor))
          .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[],\"nextCursor\":\""+cursor+"\"}}",MediaType.APPLICATION_JSON));
        assertThrows(IllegalStateException.class,()->lookup.searchRequirements(key,"t","p","1",cursor.toString()));
        assertThrows(IllegalStateException.class,()->lookup.search(key,"t","p","1",cursor));server.verify();
    }
    @Test void searchesTestCasesUsingTheCallersKey() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var id=UUID.randomUUID();var key="dfk_"+"c".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/test-cases/search?q=CASE-1"))
          .andExpect(header("X-API-Key",key)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"id\":\""+id+"\",\"code\":\"CASE-00001\",\"title\":\"Case\",\"version\":1}],\"nextCursor\":null}}",MediaType.APPLICATION_JSON));
        assertEquals(id,lookup.searchTestCases(key,"t","p","CASE-1",null).items().getFirst().id());server.verify();
    }
    @Test void rejectsInvalidCaseResultsAndRepeatedCursor() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var cursor=UUID.randomUUID();var key="dfk_"+"c".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/test-cases/search?q=1&after="+cursor))
          .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[],\"nextCursor\":\""+cursor+"\"}}",MediaType.APPLICATION_JSON));
        assertThrows(IllegalStateException.class,()->lookup.searchTestCases(key,"t","p","1",cursor));server.verify();
    }
    @Test void discoversGuestProjectsWithTheirOwningTenant() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var key="dfk_"+"a".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/home/invited-projects?limit=50"))
          .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"project\":{\"tenantId\":{\"value\":\"owner\"},\"localId\":\"p\"},\"name\":\"协作项目\"}],\"nextCursor\":null}}",MediaType.APPLICATION_JSON));
        var result=lookup.invited(key,"home",null);assertEquals("owner",result.items().getFirst().tenant());assertEquals("p",result.items().getFirst().id());server.verify();
    }
    @Test void forwardsGuestProjectCursorAndRejectsRepeatedCursor() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var id=UUID.randomUUID();
        var cursor=new DevFlowApiKeyLookup.InvitationCursor("owner","p",id);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/home/invited-projects?limit=50&afterTenant=owner&afterProject=p&afterId="+id))
          .andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[],\"nextCursor\":{\"ownerTenant\":\"owner\",\"projectId\":\"p\",\"id\":\""+id+"\"}}}",MediaType.APPLICATION_JSON));
        assertThrows(IllegalStateException.class,()->lookup.invited("dfk_"+"a".repeat(43),"home",cursor));server.verify();
    }
    @Test void discoversOnlyWellFormedDirectoryRowsInTheRequestedTenant() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);var key="dfk_"+"a".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants?limit=50"))
          .andExpect(header("X-API-Key",key)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"id\":{\"value\":\"t\"},\"name\":\"Team\"}],\"nextCursor\":null,\"incomplete\":false}}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects?limit=50"))
          .andExpect(header("X-API-Key",key)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"project\":{\"tenantId\":{\"value\":\"other\"},\"localId\":\"p\"},\"name\":\"Project\"}],\"nextCursor\":null}}",MediaType.APPLICATION_JSON));
        assertEquals("t",lookup.tenants(key,null).items().getFirst().id());
        assertThrows(IllegalStateException.class,()->lookup.projects(key,"t",null));server.verify();
    }
    @Test void searchesRequirementsWithTheSuppliedKey() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var id=UUID.randomUUID();var key="dfk_"+"b".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/requirements/search?q=REQ-1"))
          .andExpect(header("X-API-Key",key)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"id\":\""+id+"\",\"code\":\"REQ-00001\",\"title\":\"Requirement\",\"version\":1}],\"nextCursor\":null}}",MediaType.APPLICATION_JSON));
        assertEquals(id,lookup.searchRequirements(key,"t","p","REQ-1",null).items().getFirst().id());server.verify();
    }
    @Test void searchesByVisibleWorkItemNumber() {
        var rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        var transport=mock(TrustedOidcTransport.class);when(transport.restTemplate()).thenReturn(rest);
        var lookup=new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"),transport);
        var id=UUID.randomUUID();var key="dfk_"+"a".repeat(43);
        server.expect(requestTo("https://devflow.example.test/api/open/v1/tenants/t/projects/p/work-items/search?q=TASK-1"))
          .andExpect(header("X-API-Key",key)).andRespond(withSuccess("{\"success\":true,\"result\":{\"items\":[{\"id\":\""+id+"\",\"code\":\"TASK-00001\",\"title\":\"Test\",\"type\":\"TASK\"}],\"nextCursor\":null}}",MediaType.APPLICATION_JSON));
        assertEquals(id,lookup.search(key,"t","p","TASK-1",null).items().getFirst().id());server.verify();
    }
    @Test void usesCallerKeyAndChecksReturnedProjectWithoutIdentityService() {
        var rest = new RestTemplate(); var server = MockRestServiceServer.bindTo(rest).build();
        var transport = mock(TrustedOidcTransport.class); when(transport.restTemplate()).thenReturn(rest);
        var lookup = new DevFlowApiKeyLookup(URI.create("https://devflow.example.test"), transport);
        var id = UUID.randomUUID(); var key = "dfk_" + "a".repeat(43);
        var url = "https://devflow.example.test/api/open/v1/tenants/devtenant/projects/p/work-items/" + id;
        var payload = "{\"success\":true,\"result\":{\"id\":{\"value\":\"" + id + "\"},\"project\":{\"tenantId\":{\"value\":\"devtenant\"},\"localId\":\"p\"},\"title\":\"Test\",\"type\":\"TASK\"}}";
        server.expect(requestTo(url)).andExpect(header("X-API-Key", key)).andExpect(headerDoesNotExist("Authorization"))
            .andRespond(withSuccess(payload, MediaType.APPLICATION_JSON));
        server.expect(requestTo(url)).andRespond(withSuccess(payload.replace("devtenant", "other"), MediaType.APPLICATION_JSON));
        assertEquals("Test", lookup.workItem(key, "devtenant", "p", id).title());
        assertThrows(IllegalStateException.class, () -> lookup.workItem(key, "devtenant", "p", id));
        assertThrows(IllegalArgumentException.class, () -> lookup.workItem(key, "..", "p", id));
        server.verify();
    }
    @Test void unauthenticatedMsgFlowCallerCannotUseLookup() {
        var lookup = mock(DevFlowApiKeyLookup.class);
        var controller = new DevFlowApiKeyLookupController(lookup,"https://devflow.example.test");
        assertEquals(HttpStatus.FORBIDDEN, controller.publishDiscussion(null,"secret",new DevFlowApiKeyLookupController.PublicationQuery("t","p",null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.find(null, "secret", new DevFlowApiKeyLookupController.Query("t", "p", UUID.randomUUID())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.tenants(null,"secret",new DevFlowApiKeyLookupController.DirectoryQuery(null,null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.projects(null,"secret",new DevFlowApiKeyLookupController.DirectoryQuery("t",null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.invited(null,"secret",new DevFlowApiKeyLookupController.InvitedQuery("t",null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.searchTestCases(null,"secret",new DevFlowApiKeyLookupController.CaseQuery("t","p","1",null)).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, controller.create(null,"secret",new DevFlowApiKeyLookupController.CreateQuery("t","p",UUID.randomUUID(),"Task","TASK")).getStatusCode());
        verifyNoInteractions(lookup);
    }
}
