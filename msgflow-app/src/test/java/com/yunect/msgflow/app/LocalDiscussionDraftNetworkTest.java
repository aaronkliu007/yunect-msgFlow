package com.yunect.msgflow.app;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** 本地登录员工从真实消息生成工作草稿，并在失去会话权限后被拒绝。 */
@EnabledIfSystemProperty(named="msgflow.local-workflow-test",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"yun.oidc.mode=off","server.servlet.session.cookie.secure=false",
    "msgflow.accounts.enabled=true","msgflow.accounts.tenant-id=tenant","msgflow.core.storage.enabled=true","msgflow.modules.workflow.enabled=true"})
@ActiveProfiles("local-chat-test")
@Import(LocalChatNetworkTest.Storage.class)
class LocalDiscussionDraftNetworkTest {
    @LocalServerPort int port;
    @Autowired @Qualifier("accountDataSource") DataSource accounts;
    @Autowired @Qualifier("dataSource") DataSource core;
    @Test void selectedChatBecomesEditableDraftOnlyWhileVisible() throws Exception {
        var hash=new Pbkdf2PasswordHasher().hash("test-password-123".toCharArray());
        try(var c=accounts.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account VALUES ('tenant','alice','alice',?,TRUE,0)")){s.setString(1,hash);s.executeUpdate();}
        try(var c=core.getConnection();var s=c.createStatement()){
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','tenant','room','alice',CURRENT_TIMESTAMP,TRUE,TRUE)");
            s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','tenant','room','one',CURRENT_TIMESTAMP,'需求确认','alice'),('https://msgflow.local','tenant','room','two',CURRENT_TIMESTAMP,'负责跟进','alice')");
        }
        var cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);var http=HttpClient.newBuilder().cookieHandler(cookies).build();
        var csrf=send(http,"GET","/api/csrf",null,null);assertEquals(204,csrf.statusCode());
        var token=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
        assertEquals(204,send(http,"POST","/api/local-login","{\"username\":\"alice\",\"password\":\"test-password-123\"}",token).statusCode());
        String path="/api/conversations/room/work-item-drafts", selection="{\"messageIds\":[\"one\",\"two\"]}";
        var draft=send(http,"POST",path,selection,token);assertEquals(200,draft.statusCode());
        var json=tools.jackson.databind.json.JsonMapper.shared().readTree(draft.body());
        assertEquals("需求确认\n\n负责跟进",json.get("editableText").asString());assertEquals("one",json.get("sources").get(0).get("messageId").asString());
        assertEquals(404,send(http,"POST",path,"{\"messageIds\":[\"one\",\"missing\"]}",token).statusCode());
        try(var c=core.getConnection();var s=c.createStatement()){s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE subject_id='alice'");}
        assertEquals(404,send(http,"POST",path,selection,token).statusCode());
    }
    private HttpResponse<String> send(HttpClient http,String method,String path,String body,String csrf) throws Exception {
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
        if(body==null)request.GET();else request.header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).method(method,HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(),HttpResponse.BodyHandlers.ofString());
    }
}
