package com.yunect.msgflow.app;

import java.io.InputStreamReader;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="msgflow.open-grant-network-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"yun.oidc.mode=off","server.servlet.session.cookie.secure=false","server.forward-headers-strategy=framework",
    "msgflow.accounts.enabled=true","msgflow.accounts.tenant-id=chat-tenant","msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true",
    "msgflow.modules.workflow.open-grants.enabled=true","msgflow.openapi.enabled=true","msgflow.openapi.client-id=devflow","msgflow.openapi.client-origin=https://devflow.test","msgflow.openapi.tenant-id=chat-tenant"})
@ActiveProfiles("local-chat-test")
@Import({LocalChatNetworkTest.Storage.class,OpenDiscussionGrantNetworkTest.WorkflowStorage.class})
class OpenDiscussionGrantNetworkTest {
    private static final String KEY="devflow-test-api-key-123456";
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry){registry.add("msgflow.openapi.key-hash",()->new Pbkdf2PasswordHasher().hash(KEY.toCharArray()));}
    @LocalServerPort int port;@Autowired @Qualifier("accountDataSource") DataSource accounts;@Autowired @Qualifier("dataSource") DataSource core;
    @Test void keyAndExplicitGrantReadMessagesOnlyWhileOwnerRetainsAccess() throws Exception {
        String hash=new Pbkdf2PasswordHasher().hash("test-password-123".toCharArray());
        try(var c=accounts.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account VALUES ('chat-tenant','alice','alice',?,TRUE,0)")){s.setString(1,hash);s.executeUpdate();}
        try(var c=core.getConnection();var s=c.createStatement()){
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','chat-tenant','room','alice',CURRENT_TIMESTAMP,TRUE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','chat-tenant','room','one',CURRENT_TIMESTAMP,'讨论决定','alice')");
        }
        var cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);var http=HttpClient.newBuilder().cookieHandler(cookies).build();
        assertEquals(204,call(http,"GET","/api/csrf",null,null,null,false).statusCode());
        String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
        assertEquals(204,call(http,"POST","/api/local-login","{\"username\":\"alice\",\"password\":\"test-password-123\"}",csrf,null,false).statusCode());
        var capability=call(http,"GET","/api/discussion-grants/capability",null,null,null,false);assertEquals(200,capability.statusCode());assertTrue(capability.body().contains("https://devflow.test"));
        String id=UUID.randomUUID().toString(),secret="grant1-"+UUID.randomUUID();String create="{\"id\":\""+id+"\",\"secret\":\""+secret+"\",\"messageIds\":[\"one\"],\"text\":\"整理后的决定\"}";
        assertEquals(204,call(http,"POST","/api/conversations/room/discussion-grants",create,csrf,null,false).statusCode());
        String input="{\"id\":\""+id+"\",\"secret\":\""+secret+"\"}";
        assertEquals(401,call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/read",input,null,null,true).statusCode());
        assertEquals(401,call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/read",input,null,KEY,false).statusCode());
        var read=call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/read",input,null,KEY,true);
        assertEquals(200,read.statusCode());assertTrue(read.body().contains("整理后的决定"));assertTrue(read.body().contains("讨论决定"));assertTrue(read.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        String item=UUID.randomUUID().toString();String target="\"tenantId\":\"dev-tenant\",\"projectId\":\"project\",\"workItemId\":\""+item+"\"";
        String complete="{\"id\":\""+id+"\",\"secret\":\""+secret+"\","+target+"}";
        assertEquals(204,call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/complete",complete,null,KEY,true).statusCode());
        var link=call(HttpClient.newHttpClient(),"POST","/open-api/v1/work-item-discussion-source","{"+target+"}",null,KEY,true);
        assertEquals(200,link.statusCode());assertTrue(link.body().contains("room"));assertFalse(link.body().contains("讨论决定"));
        assertEquals(404,call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/read",input.replace(secret,"grant1-"+UUID.randomUUID()),null,KEY,true).statusCode());
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='alice'");}
        assertEquals(404,call(HttpClient.newHttpClient(),"POST","/open-api/v1/discussion-grants/read",input,null,KEY,true).statusCode());
    }
    private HttpResponse<String> call(HttpClient client,String method,String path,String body,String csrf,String key,boolean secure)throws Exception {
        var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));if(secure)req.header("X-Forwarded-Proto","https");if(key!=null)req.header("X-API-Key",key);
        if(body==null)req.GET();else{req.header("Content-Type","application/json");if(csrf!=null)req.header("X-CSRF-TOKEN",csrf);req.method(method,HttpRequest.BodyPublishers.ofString(body));}
        return client.send(req.build(),HttpResponse.BodyHandlers.ofString());
    }
    @TestConfiguration(proxyBeanMethods=false) @Profile("local-chat-test")
    static class WorkflowStorage {
        @Bean(name="workflowDataSource") DataSource workflowDataSource() throws Exception {
            String url=System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_URL");DataSource source;String schema;
            if(url==null||url.isBlank()){var h2=new JdbcDataSource();h2.setURL("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1");source=h2;schema="/db/workflow/";}
            else {if(!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_workflow_test(?:\\?.*)?"))throw new IllegalArgumentException("Invalid test database");source=new org.springframework.jdbc.datasource.DriverManagerDataSource(url,System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"));schema="/db/workflow/mysql/";}
            try(var c=source.getConnection()){for(String name:new String[]{"V4__external_discussion_link.sql","V5__discussion_grant.sql"})try(var in=getClass().getResourceAsStream(schema+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}return source;
        }
    }
}
