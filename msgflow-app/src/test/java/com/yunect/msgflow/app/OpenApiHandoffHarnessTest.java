package com.yunect.msgflow.app;

import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** Temporary real msgFlow HTTPS server, owned only by the cross-product test. */
@EnabledIfSystemProperty(named="msgflow.open-api-harness",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
 "yun.oidc.mode=off","msgflow.accounts.enabled=true","msgflow.accounts.tenant-id=chat-tenant","msgflow.core.storage.enabled=true",
 "msgflow.modules.workflow.enabled=true","msgflow.modules.workflow.open-grants.enabled=true","msgflow.openapi.enabled=true",
 "msgflow.openapi.client-id=devflow","msgflow.openapi.client-origin=https://devflow.test","msgflow.openapi.tenant-id=chat-tenant"})
@ActiveProfiles("local-chat-test")
@Import({LocalChatNetworkTest.Storage.class,OpenDiscussionGrantNetworkTest.WorkflowStorage.class,OpenApiHandoffHarnessTest.FaultInjection.class})
class OpenApiHandoffHarnessTest {
 @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods=false)
 static class FaultInjection {
  @org.springframework.context.annotation.Bean org.springframework.boot.web.servlet.FilterRegistrationBean<org.springframework.web.filter.OncePerRequestFilter> failOneCompletion(){
   var filter=new org.springframework.web.filter.OncePerRequestFilter(){@Override protected void doFilterInternal(jakarta.servlet.http.HttpServletRequest request,jakarta.servlet.http.HttpServletResponse response,jakarta.servlet.FilterChain chain) throws java.io.IOException,jakarta.servlet.ServletException {
    Path marker=Path.of(System.getenv("MSGFLOW_CROSS_DIR"),"fail-next-completion");
    if(request.getRequestURI().equals("/open-api/v1/discussion-grants/complete")&&Files.deleteIfExists(marker)){response.setStatus(503);return;}chain.doFilter(request,response);
   }};
   var registration=new org.springframework.boot.web.servlet.FilterRegistrationBean<org.springframework.web.filter.OncePerRequestFilter>(filter);registration.setOrder(-200);return registration;
  }
 }
 static final String KEY="temporary-cross-product-key-123456";
 @DynamicPropertySource static void config(DynamicPropertyRegistry p){
  p.add("msgflow.openapi.key-hash",()->new Pbkdf2PasswordHasher().hash(KEY.toCharArray()));
  p.add("server.ssl.key-store",()->System.getenv("MSGFLOW_CROSS_KEYSTORE"));
  p.add("server.ssl.key-store-password",()->"temporary-test-password");
  p.add("server.ssl.key-store-type",()->"PKCS12");
  p.add("server.ssl.enabled",()->"true");
  p.add("server.address",()->System.getenv("MSGFLOW_CROSS_HOST"));
  if(System.getenv("MSGFLOW_CROSS_CLIENT_ORIGIN")!=null)p.add("msgflow.openapi.client-origin",()->System.getenv("MSGFLOW_CROSS_CLIENT_ORIGIN"));
  if("true".equals(System.getenv("MSGFLOW_TEST_DIRECT_API"))){p.add("msgflow.devflow.apikey.enabled",()->"true");p.add("msgflow.devflow.origin",()->"https://"+System.getenv("MSGFLOW_CROSS_HOST")+":18445");p.add("msgflow.devflow.networks",()->System.getenv("MSGFLOW_CROSS_HOST")+"/32");p.add("msgflow.devflow.web-origin",()->System.getenv("MSGFLOW_CROSS_CLIENT_ORIGIN"));}
  if("true".equals(System.getenv("MSGFLOW_BROWSER_CHAT_TEST"))){p.add("msgflow.core.read-state.enabled",()->"true");p.add("msgflow.core.replies.enabled",()->"true");p.add("msgflow.core.mentions.enabled",()->"true");p.add("msgflow.core.direct.enabled",()->"true");p.add("msgflow.core.group.enabled",()->"true");p.add("msgflow.core.directory.enabled",()->"true");p.add("msgflow.directory.administrators",()->"chat-tenant:alice");}
 }
 @LocalServerPort int port; @Autowired @Qualifier("accountDataSource") DataSource accounts; @Autowired @Qualifier("dataSource") DataSource core;
 @Test void serveExplicitGrantUntilConsumerFinishes() throws Exception {
  Path dir=Path.of(System.getenv("MSGFLOW_CROSS_DIR"));String host=System.getenv("MSGFLOW_CROSS_HOST");
  assertTrue(Files.isDirectory(dir));
  try(var c=accounts.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account VALUES ('chat-tenant',?,?,?,TRUE,0)")){
   var hash=new Pbkdf2PasswordHasher().hash("temporary-password-123".toCharArray());for(String user:List.of("alice","bob","charlie","dave")){s.setString(1,user);s.setString(2,user);s.setString(3,hash);s.executeUpdate();}
  }
  try(var c=core.getConnection();var s=c.createStatement()){
   s.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','chat-tenant','room','alice',CURRENT_TIMESTAMP,TRUE,TRUE)");
   s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','chat-tenant','room','one',CURRENT_TIMESTAMP,'实际讨论内容','alice')");
   s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','chat-tenant','room','two',CURRENT_TIMESTAMP,'另一条讨论','alice')");
   if("true".equals(System.getenv("MSGFLOW_BROWSER_CHAT_TEST")))for(String user:List.of("alice","bob","charlie","dave"))s.execute("INSERT INTO msgflow_core_employee VALUES ('https://msgflow.local','chat-tenant','"+user+"','"+user+"','研发',TRUE,1)");
  }
  var ks=KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(Path.of(System.getenv("MSGFLOW_CROSS_KEYSTORE")))){ks.load(in,"temporary-test-password".toCharArray());}
  var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);var ssl=SSLContext.getInstance("TLS");ssl.init(null,tm.getTrustManagers(),null);
  var cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);var http=HttpClient.newBuilder().cookieHandler(cookies).sslContext(ssl).build();String origin="https://"+host+":"+port;
  assertEquals(204,http.send(HttpRequest.newBuilder(URI.create(origin+"/api/csrf")).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode());
  String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
  var login=HttpRequest.newBuilder(URI.create(origin+"/api/local-login")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"alice\",\"password\":\"temporary-password-123\"}")).build();
  assertEquals(204,http.send(login,HttpResponse.BodyHandlers.discarding()).statusCode());
  var grant=UUID.randomUUID();String secret="grant1-"+UUID.randomUUID();String body="{\"id\":\""+grant+"\",\"secret\":\""+secret+"\",\"messageIds\":[\"one\"],\"text\":\"交接整理内容\"}";
  var create=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(body)).build();
  assertEquals(204,http.send(create,HttpResponse.BodyHandlers.discarding()).statusCode());
  var newGrant=UUID.randomUUID();String newSecret="grant1-"+UUID.randomUUID();String newBody="{\"id\":\""+newGrant+"\",\"secret\":\""+newSecret+"\",\"messageIds\":[\"one\"],\"text\":\"重新授权的讨论\"}";
  var createAgain=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(newBody)).build();
  assertEquals(204,http.send(createAgain,HttpResponse.BodyHandlers.discarding()).statusCode());
  var conflictGrant=UUID.randomUUID();String conflictSecret="grant1-"+UUID.randomUUID();String conflictBody="{\"id\":\""+conflictGrant+"\",\"secret\":\""+conflictSecret+"\",\"messageIds\":[\"two\"],\"text\":\"另一条讨论\"}";
  var createConflict=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(conflictBody)).build();assertEquals(204,http.send(createConflict,HttpResponse.BodyHandlers.discarding()).statusCode());
  String metadata=tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(Map.of("origin",origin,"grant",grant.toString(),"secret",secret,"newGrant",newGrant.toString(),"newSecret",newSecret,"conflictGrant",conflictGrant.toString(),"conflictSecret",conflictSecret,"key",KEY));
  Files.writeString(dir.resolve("ready.tmp"),metadata,StandardOpenOption.CREATE_NEW);
  Files.move(dir.resolve("ready.tmp"),dir.resolve("ready.json"),StandardCopyOption.ATOMIC_MOVE);
  long deadline=System.nanoTime()+Duration.ofMinutes(5).toNanos();while(!Files.exists(dir.resolve("done"))&&System.nanoTime()<deadline){
   if(Files.deleteIfExists(dir.resolve("revoke-alice"))){try(var c=core.getConnection();var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=FALSE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){s.setString(1,"https://msgflow.local");s.setString(2,"chat-tenant");s.setString(3,"room");s.setString(4,"alice");assertEquals(1,s.executeUpdate());}Files.writeString(dir.resolve("alice-revoked"),"done",StandardOpenOption.CREATE_NEW);}
   Thread.sleep(200);
  }
  assertTrue(Files.exists(dir.resolve("done")),"consumer did not finish");
 }
}
