package com.yunect.msgflow.app;

import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.directory-http-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "yun.oidc.mode=resource-server","yun.oidc.issuer=https://identity.example.test","yun.oidc.audience=msgflow-api",
    "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks","msgflow.core.storage.enabled=true","msgflow.core.direct.enabled=true",
    "msgflow.core.directory.enabled=true","msgflow.directory.administrators=tenant:employee",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect","msgflow.identity.introspection-client-id=test-client","msgflow.identity.introspection-client-secret=test-secret"})
@Import(IdentityHttpTest.TestJwks.class)
class EmployeeDirectoryHttpTest {
    @Autowired DataSource dataSource;@LocalServerPort int port;
    @Test void authenticatedProductRolesManageEmployeesAndDisableRevokesChat() throws Exception {
        try(var c=dataSource.getConnection()){for(var path:List.of("/db/core/V2__direct_conversation.sql","/db/core/V3__employee_directory.sql","/db/core/V4__directory_roles.sql","/db/core/V5__directory_audit.sql"))
            try(var in=getClass().getResourceAsStream(path)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
        String owner=IdentityHttpTest.jwtForSubject("employee"),peer=IdentityHttpTest.jwtForSubject("peer");
        assertEquals(401,request("GET","/api/directory/capability",null,null).statusCode());
        assertTrue(request("GET","/api/directory/capability",owner,null).body().contains("\"manage\":true"));
        assertEquals(200,employee(owner,"employee","小王",true,0).statusCode());assertEquals(200,employee(owner,"peer","小李",true,0).statusCode());
        assertEquals(409,employee(owner,"peer","冲突",true,0).statusCode());
        assertEquals(403,employee(peer,"new","越权",true,0).statusCode());
        var contacts=request("GET","/api/contacts?keyword=%E7%A0%94%E5%8F%91",owner,null);assertEquals(200,contacts.statusCode());assertTrue(contacts.body().contains("小李"));assertFalse(contacts.body().contains("小王"));
        var opened=request("POST","/api/direct-conversations",owner,"{\"targetSubjectId\":\"peer\"}");assertEquals(200,opened.statusCode());
        String room=new com.fasterxml.jackson.databind.ObjectMapper().readTree(opened.body()).get("conversationId").asText();
        var label=request("GET","/api/conversations/"+room+"/direct-info",owner,null);assertEquals(200,label.statusCode());assertTrue(label.body().contains("小李"));assertTrue(label.body().contains("\"subjectId\":\"peer\""));
        var reverse=request("GET","/api/conversations/"+room+"/direct-info",peer,null);assertEquals(200,reverse.statusCode());assertTrue(reverse.body().contains("\"subjectId\":\"employee\""));
        assertEquals(404,request("GET","/api/conversations/"+room+"/direct-info",IdentityHttpTest.jwtWithTenant("other"),null).statusCode());
        assertEquals(200,request("POST","/api/conversations/"+room+"/messages",owner,"{\"messageId\":\"one\",\"content\":\"hello\"}").statusCode());
        assertEquals(200,request("GET","/api/conversations/"+room+"/messages/one",peer,null).statusCode());
        assertEquals(204,request("PUT","/api/directory/administrators",owner,"{\"subjectId\":\"peer\",\"enabled\":true}").statusCode());
        assertEquals(200,employee(peer,"new","新员工",true,0).statusCode());
        assertEquals(204,request("PUT","/api/directory/administrators",owner,"{\"subjectId\":\"peer\",\"enabled\":false}").statusCode());
        assertEquals(403,employee(peer,"new","新员工",true,1).statusCode());
        assertEquals(200,employee(owner,"peer","小李",false,1).statusCode());
        assertTrue(request("GET","/api/conversations/"+room+"/direct-info",owner,null).body().contains("\"enabled\":false"));
        assertEquals(404,request("GET","/api/conversations/"+room+"/direct-info",peer,null).statusCode());
        assertEquals(404,request("GET","/api/conversations/"+room+"/messages/one",peer,null).statusCode());
        assertEquals(404,request("POST","/api/conversations/"+room+"/messages",peer,"{\"messageId\":\"two\",\"content\":\"blocked\"}").statusCode());
        assertTrue(request("GET","/api/contacts/capability",peer,null).body().contains("\"available\":false"));
        assertEquals(403,request("GET","/api/directory/employees?keyword=",IdentityHttpTest.jwtWithTenant("other"),null).statusCode());
    }
    private HttpResponse<String> employee(String token,String id,String name,boolean enabled,long version)throws Exception {
        return request("PUT","/api/directory/employees",token,"{\"subjectId\":\""+id+"\",\"displayName\":\""+name+"\",\"organization\":\"研发\",\"enabled\":"+enabled+",\"version\":"+version+"}");
    }
    private HttpResponse<String> request(String method,String path,String token,String body)throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));if(token!=null)builder.header("Authorization","Bearer "+token);
        if(body==null)builder.method(method,HttpRequest.BodyPublishers.noBody());else builder.header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body));
        return HttpClient.newHttpClient().send(builder.build(),HttpResponse.BodyHandlers.ofString());
    }
}
