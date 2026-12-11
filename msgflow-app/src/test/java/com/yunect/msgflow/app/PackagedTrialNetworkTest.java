package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.JdbcIdentityBootstrap;
import com.yunect.msgflow.identity.api.AccountManagement;
import java.io.InputStreamReader;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** Starts the packaged product as a separate process with dedicated MySQL databases. */
@EnabledIfSystemProperty(named="msgflow.packaged-trial-test",matches="true")
class PackagedTrialNetworkTest {
 private static DataSource source(String kind,String expected){
  String url=System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_URL"),user=System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_USER"),password=System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_PASSWORD");
  if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/"+expected+"(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated test database");
  return new DriverManagerDataSource(url,user,password);
 }
 private void migrate(DataSource source,String module,String... files)throws Exception{
  try(var c=source.getConnection()){for(String name:files)try(var in=getClass().getResourceAsStream("/db/"+module+"/mysql/"+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
 }
 @Test void packagedApplicationSupportsLocalAccountsChatAndOpenApi() throws Exception {
  var core=source("CORE","msgflow_test");var accounts=source("ACCOUNT","msgflow_account_test");
  String workflowUrl=System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_URL");assertTrue(workflowUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_workflow_test(?:\\?.*)?"));
  var workflow=new DriverManagerDataSource(workflowUrl,System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"));
  for(String[] login:List.of(
    new String[]{System.getenv("MSGFLOW_LOCAL_TEST_CORE_USER"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_PASSWORD"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL")},
    new String[]{System.getenv("MSGFLOW_LOCAL_TEST_CORE_USER"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_PASSWORD"),workflowUrl},
    new String[]{System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_USER"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL")},
    new String[]{System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_USER"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD"),workflowUrl},
    new String[]{System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"),System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL")},
    new String[]{System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"),System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"),System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL")}))
   assertThrows(java.sql.SQLException.class,()->java.sql.DriverManager.getConnection(login[2],login[0],login[1]));
  migrate(accounts,"identity","V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql");
  migrate(core,"core","V1__message_read_model.sql","V2__direct_conversation.sql","V3__employee_directory.sql","V4__directory_roles.sql","V5__directory_audit.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql");
  migrate(workflow,"workflow","V1__discussion_link.sql","V3__work_item_card.sql","V4__external_discussion_link.sql","V5__discussion_grant.sql");
  new JdbcIdentityBootstrap(accounts,new Pbkdf2PasswordHasher()).create(new AccountManagement.Actor("https://msgflow.local","tenant","alice"),"alice","temporary-password-123".toCharArray());
  int port;try(var socket=new ServerSocket(0,0,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
  var jar=Path.of("target","msgflow-app-0.1.0-SNAPSHOT.jar").toAbsolutePath();assertTrue(Files.exists(jar),"Build the workflow package first");
  var javaExecutable=Path.of(System.getProperty("java.home"),"bin","java.exe").toString();
  var builder=new ProcessBuilder(javaExecutable,"-jar",jar.toString());builder.redirectErrorStream(true);builder.redirectOutput(Path.of("target","packaged-trial-test.log").toFile());
  var e=builder.environment();e.put("SERVER_PORT",String.valueOf(port));e.put("SERVER_FORWARD_HEADERS_STRATEGY","framework");e.put("MSGFLOW_SESSION_COOKIE_SECURE","false");
  e.put("SPRING_DATASOURCE_URL",System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL"));e.put("SPRING_DATASOURCE_USERNAME",System.getenv("MSGFLOW_LOCAL_TEST_CORE_USER"));e.put("SPRING_DATASOURCE_PASSWORD",System.getenv("MSGFLOW_LOCAL_TEST_CORE_PASSWORD"));
  e.put("MSGFLOW_ACCOUNTS_STORAGE_ENABLED","true");e.put("MSGFLOW_ACCOUNTS_STORAGE_URL",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL"));e.put("MSGFLOW_ACCOUNTS_STORAGE_USERNAME",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_USER"));e.put("MSGFLOW_ACCOUNTS_STORAGE_PASSWORD",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD"));
  e.put("MSGFLOW_WORKFLOW_STORAGE_ENABLED","true");e.put("MSGFLOW_WORKFLOW_STORAGE_URL",workflowUrl);e.put("MSGFLOW_WORKFLOW_STORAGE_USERNAME",System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"));e.put("MSGFLOW_WORKFLOW_STORAGE_PASSWORD",System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"));
  e.put("MSGFLOW_ACCOUNTS_ENABLED","true");e.put("MSGFLOW_ACCOUNTS_TENANT_ID","tenant");e.put("MSGFLOW_CORE_STORAGE_ENABLED","true");e.put("MSGFLOW_CORE_DIRECTORY_ENABLED","true");e.put("MSGFLOW_CORE_DIRECT_ENABLED","true");e.put("MSGFLOW_CORE_GROUP_ENABLED","true");e.put("MSGFLOW_DIRECTORY_ADMINISTRATORS","tenant:alice");
  e.put("MSGFLOW_CORE_READ_STATE_ENABLED","true");e.put("MSGFLOW_CORE_REPLIES_ENABLED","true");e.put("MSGFLOW_CORE_MENTIONS_ENABLED","true");e.put("MSGFLOW_MODULES_WORKFLOW_ENABLED","true");e.put("MSGFLOW_MODULES_WORKFLOW_OPEN_GRANTS_ENABLED","true");e.put("MSGFLOW_OPENAPI_ENABLED","true");e.put("MSGFLOW_OPENAPI_CLIENT_ID","devflow");e.put("MSGFLOW_OPENAPI_CLIENT_ORIGIN","https://devflow.test");e.put("MSGFLOW_OPENAPI_TENANT_ID","tenant");
  String key="temporary-api-key-123456";e.put("MSGFLOW_OPENAPI_KEY_HASH",new Pbkdf2PasswordHasher().hash(key.toCharArray()));
  String containerImage=System.getenv("MSGFLOW_TEST_CONTAINER_IMAGE"),containerName=null;
  if(containerImage!=null && !containerImage.isBlank()){
   String network=System.getenv("MSGFLOW_TEST_CONTAINER_NETWORK");assertNotNull(network,"Missing isolated container network");
   containerName="msgflow-business-"+UUID.randomUUID().toString().replace("-","");
   var names=List.of("SERVER_PORT","SERVER_ADDRESS","SERVER_FORWARD_HEADERS_STRATEGY","MSGFLOW_SESSION_COOKIE_SECURE",
    "SPRING_DATASOURCE_URL","SPRING_DATASOURCE_USERNAME","SPRING_DATASOURCE_PASSWORD",
    "MSGFLOW_ACCOUNTS_STORAGE_ENABLED","MSGFLOW_ACCOUNTS_STORAGE_URL","MSGFLOW_ACCOUNTS_STORAGE_USERNAME","MSGFLOW_ACCOUNTS_STORAGE_PASSWORD",
    "MSGFLOW_WORKFLOW_STORAGE_ENABLED","MSGFLOW_WORKFLOW_STORAGE_URL","MSGFLOW_WORKFLOW_STORAGE_USERNAME","MSGFLOW_WORKFLOW_STORAGE_PASSWORD",
    "MSGFLOW_ACCOUNTS_ENABLED","MSGFLOW_ACCOUNTS_TENANT_ID","MSGFLOW_CORE_STORAGE_ENABLED","MSGFLOW_CORE_DIRECTORY_ENABLED",
    "MSGFLOW_CORE_DIRECT_ENABLED","MSGFLOW_CORE_GROUP_ENABLED","MSGFLOW_DIRECTORY_ADMINISTRATORS","MSGFLOW_CORE_READ_STATE_ENABLED",
    "MSGFLOW_CORE_REPLIES_ENABLED","MSGFLOW_CORE_MENTIONS_ENABLED","MSGFLOW_MODULES_WORKFLOW_ENABLED","MSGFLOW_MODULES_WORKFLOW_OPEN_GRANTS_ENABLED",
    "MSGFLOW_OPENAPI_ENABLED","MSGFLOW_OPENAPI_CLIENT_ID","MSGFLOW_OPENAPI_CLIENT_ORIGIN","MSGFLOW_OPENAPI_TENANT_ID","MSGFLOW_OPENAPI_KEY_HASH");
   e.put("SERVER_PORT","8080");e.put("SERVER_ADDRESS","0.0.0.0");
   for(String url:List.of("SPRING_DATASOURCE_URL","MSGFLOW_ACCOUNTS_STORAGE_URL","MSGFLOW_WORKFLOW_STORAGE_URL"))
    e.put(url,e.get(url).replaceFirst("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/","jdbc:mysql://mysql:3306/"));
   var args=new ArrayList<String>(List.of("docker","run","--rm","--name",containerName,"--network",network,"--read-only","--tmpfs","/tmp:rw,noexec,nosuid,size=64m","-p","127.0.0.1:"+port+":8080"));
   for(String name:names){args.add("-e");args.add(name);}
   args.add(containerImage);
   var containerBuilder=new ProcessBuilder(args);containerBuilder.environment().putAll(e);containerBuilder.redirectErrorStream(true);containerBuilder.redirectOutput(Path.of("target","packaged-trial-test.log").toFile());builder=containerBuilder;
  }
  Process process=builder.start();
  try{
   var alice=new Browser(port);var bob=new Browser(port);long deadline=System.nanoTime()+Duration.ofSeconds(45).toNanos();boolean ready=false;
   while(System.nanoTime()<deadline&&process.isAlive()){try{if(alice.get("/api/csrf").statusCode()==204){ready=true;break;}}catch(Exception ignored){}Thread.sleep(200);}
   assertTrue(ready,"Packaged server did not start; see target/packaged-trial-test.log");assertEquals(401,alice.get("/api/workflow/capability").statusCode());assertEquals(204,alice.login("alice").statusCode());
   var capability=alice.get("/api/workflow/capability");assertEquals(200,capability.statusCode());assertTrue(tools.jackson.databind.json.JsonMapper.shared().readTree(capability.body()).get("available").asBoolean());
   assertEquals(204,alice.securePost("/api/accounts","{\"loginName\":\"bob\",\"subjectId\":\"bob\",\"password\":\"temporary-password-123\"}").statusCode());
   for(String name:List.of("alice","bob"))assertEquals(200,alice.put("/api/directory/employees","{\"subjectId\":\""+name+"\",\"displayName\":\""+name+"\",\"organization\":\"Team\",\"enabled\":true,\"version\":0}").statusCode());
   assertEquals(204,bob.get("/api/csrf").statusCode());assertEquals(204,bob.login("bob").statusCode());
   var opened=alice.post("/api/direct-conversations","{\"targetSubjectId\":\"bob\"}");assertEquals(200,opened.statusCode());
   String room=tools.jackson.databind.json.JsonMapper.shared().readTree(opened.body()).get("conversationId").asString();String message=UUID.randomUUID().toString();
   assertEquals(200,alice.post("/api/conversations/"+room+"/messages","{\"messageId\":\""+message+"\",\"content\":\"真实工作讨论\"}").statusCode());
   assertTrue(bob.get("/api/conversations/"+room+"/messages/"+message).body().contains("真实工作讨论"));
   var found=bob.get("/api/messages/search?keyword="+java.net.URLEncoder.encode("真实工作讨论",StandardCharsets.UTF_8));assertEquals(200,found.statusCode());assertEquals(message,tools.jackson.databind.json.JsonMapper.shared().readTree(found.body()).get(0).get("messageId").asString());
   var context=bob.get("/api/conversations/"+room+"/messages/"+message+"/context");assertEquals(200,context.statusCode());assertTrue(context.body().contains("真实工作讨论"));
   var details=bob.post("/api/conversations/"+room+"/messages/details","{\"messageIds\":[\""+message+"\"]}");assertEquals(200,details.statusCode());assertEquals("alice",tools.jackson.databind.json.JsonMapper.shared().readTree(details.body()).get(0).get("senderSubjectId").asString());
   var names=bob.post("/api/conversations/"+room+"/messages/senders","{\"subjectIds\":[\"alice\"]}");assertEquals(200,names.statusCode());assertEquals("alice",tools.jackson.databind.json.JsonMapper.shared().readTree(names.body()).get(0).get("displayName").asString());


   String counts="{\"conversationIds\":[\""+room+"\"]}";var unread=bob.post("/api/conversations/read-state/counts",counts);assertEquals(200,unread.statusCode());assertEquals(1,tools.jackson.databind.json.JsonMapper.shared().readTree(unread.body()).get(room).asInt());
   var inbox=bob.get("/api/conversations/read-state/unread?limit=20");assertEquals(200,inbox.statusCode());assertEquals(room,tools.jackson.databind.json.JsonMapper.shared().readTree(inbox.body()).get(0).get("conversationId").asString());assertEquals(1,tools.jackson.databind.json.JsonMapper.shared().readTree(inbox.body()).get(0).get("count").asInt());
   var last=tools.jackson.databind.json.JsonMapper.shared().readTree(inbox.body()).get(0);var next=bob.get("/api/conversations/read-state/unread?limit=1&before="+java.net.URLEncoder.encode(last.get("latestAt").asString(),StandardCharsets.UTF_8)+"&afterConversation="+java.net.URLEncoder.encode(room,StandardCharsets.UTF_8));assertEquals(200,next.statusCode());assertEquals(0,tools.jackson.databind.json.JsonMapper.shared().readTree(next.body()).size());assertEquals(400,bob.get("/api/conversations/read-state/unread?afterConversation="+room).statusCode());
   assertEquals(204,bob.post("/api/conversations/read-state/"+room+"/read","{\"messageId\":\""+message+"\"}").statusCode());
   assertEquals(0,tools.jackson.databind.json.JsonMapper.shared().readTree(bob.get("/api/conversations/read-state/unread?limit=20").body()).size());
   try(var c=core.getConnection();var st=c.createStatement()){st.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','tenant','revoked-test','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");st.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','tenant','revoked-test','revoked-message',TIMESTAMP '2026-01-02 00:00:00','private','alice')");}
   assertTrue(bob.get("/api/conversations/read-state/unread?limit=20").body().contains("revoked-test"));
   try(var c=core.getConnection();var st=c.createStatement()){st.execute("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='revoked-test' AND subject_id='bob'");}
   assertFalse(bob.get("/api/conversations/read-state/unread?limit=20").body().contains("revoked-test"));
   String quoted=UUID.randomUUID().toString();assertEquals(200,bob.post("/api/conversations/"+room+"/message-replies","{\"messageId\":\""+quoted+"\",\"content\":\"引用回复\",\"replyTo\":\""+message+"\"}").statusCode());
   String grant=UUID.randomUUID().toString(),secret="grant1-"+UUID.randomUUID();String body="{\"id\":\""+grant+"\",\"secret\":\""+secret+"\",\"messageIds\":[\""+message+"\"],\"text\":\"整理内容\"}";
   assertEquals(204,alice.post("/api/conversations/"+room+"/discussion-grants",body).statusCode());
   var read=alice.productPost("/open-api/v1/discussion-grants/read","{\"id\":\""+grant+"\",\"secret\":\""+secret+"\"}",key);assertEquals(200,read.statusCode());assertTrue(read.body().contains("整理内容"));
   String grantInput="{\"id\":\""+grant+"\",\"secret\":\""+secret+"\"}";
   assertEquals(401,alice.productPost("/open-api/v1/discussion-grants/read",grantInput,"wrong-product-key").statusCode());
   assertEquals(404,alice.productPost("/open-api/v1/discussion-grants/read",grantInput.replace(secret,"grant1-"+UUID.randomUUID()),key).statusCode());
   try(var c=core.getConnection();var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=FALSE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){s.setString(1,"https://msgflow.local");s.setString(2,"tenant");s.setString(3,room);s.setString(4,"alice");assertEquals(1,s.executeUpdate());}
   var revokedGrant=alice.productPost("/open-api/v1/discussion-grants/read",grantInput,key);assertEquals(404,revokedGrant.statusCode());assertFalse(revokedGrant.body().contains("整理内容"));assertFalse(revokedGrant.body().contains("真实工作讨论"));
   try(var c=core.getConnection();var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=TRUE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){s.setString(1,"https://msgflow.local");s.setString(2,"tenant");s.setString(3,room);s.setString(4,"alice");assertEquals(1,s.executeUpdate());}
   assertEquals(200,alice.productPost("/open-api/v1/discussion-grants/read",grantInput,key).statusCode());
   String reply=UUID.randomUUID().toString();assertEquals(200,bob.post("/api/conversations/"+room+"/messages","{\"messageId\":\""+reply+"\",\"content\":\"收到，继续处理\"}").statusCode());
   stopServer(process,containerName);process=builder.start();
   alice=new Browser(port);bob=new Browser(port);deadline=System.nanoTime()+Duration.ofSeconds(45).toNanos();ready=false;
   while(System.nanoTime()<deadline&&process.isAlive()){try{if(alice.get("/api/csrf").statusCode()==204){ready=true;break;}}catch(Exception ignored){}Thread.sleep(200);}
   assertTrue(ready,"Packaged server did not restart; see target/packaged-trial-test.log");assertEquals(204,alice.login("alice").statusCode());assertEquals(204,bob.get("/api/csrf").statusCode());assertEquals(204,bob.login("bob").statusCode());
   assertTrue(alice.get("/api/conversations/"+room+"/messages/"+reply).body().contains("收到，继续处理"));
   assertTrue(bob.get("/api/conversations/"+room+"/messages/"+message).body().contains("真实工作讨论"));
   var references=alice.post("/api/conversations/"+room+"/message-replies/references","{\"messageIds\":[\""+quoted+"\"]}");assertEquals(200,references.statusCode());assertEquals(message,tools.jackson.databind.json.JsonMapper.shared().readTree(references.body()).get(0).get("targetMessageId").asString());
   var readAfterRestart=bob.post("/api/conversations/read-state/counts",counts);assertEquals(200,readAfterRestart.statusCode());assertEquals(0,tools.jackson.databind.json.JsonMapper.shared().readTree(readAfterRestart.body()).get(room).asInt());
   var restored=alice.productPost("/open-api/v1/discussion-grants/read","{\"id\":\""+grant+"\",\"secret\":\""+secret+"\"}",key);assertEquals(200,restored.statusCode());assertTrue(restored.body().contains("整理内容"));
   // Two senders share one ordering lock even while the first transaction is uncommitted.
   var aliceIdentity=new com.yunect.msgflow.core.api.ChatIdentity("https://msgflow.local","tenant","alice");var bobIdentity=new com.yunect.msgflow.core.api.ChatIdentity("https://msgflow.local","tenant","bob");
   var entered=new java.util.concurrent.CountDownLatch(1);var release=new java.util.concurrent.CountDownLatch(1);var fixed=java.time.Instant.parse("2026-12-02T00:00:00Z");
   var blockedClock=new java.time.Clock(){public java.time.ZoneId getZone(){return java.time.ZoneOffset.UTC;}public java.time.Clock withZone(java.time.ZoneId z){return this;}public java.time.Instant instant(){entered.countDown();try{if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("test timed out");}catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}return fixed;}};
   var delayed=new com.yunect.msgflow.core.JdbcMessageWriter(core,blockedClock,true,false,true);var later=new com.yunect.msgflow.core.JdbcMessageWriter(core,java.time.Clock.fixed(fixed.minusSeconds(60),java.time.ZoneOffset.UTC),true,false,true);var readState=new com.yunect.msgflow.core.JdbcMessageReadState(core,true);
   try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){try{var first=pool.submit(()->delayed.send(bobIdentity,room,"delayed-message","稍后提交").orElseThrow());assertTrue(entered.await(10,java.util.concurrent.TimeUnit.SECONDS));assertTrue(readState.markRead(aliceIdentity,room,reply));var second=pool.submit(()->later.send(aliceIdentity,room,"later-message","并发消息").orElseThrow());assertThrows(java.util.concurrent.TimeoutException.class,()->second.get(300,java.util.concurrent.TimeUnit.MILLISECONDS));release.countDown();var firstReceipt=first.get(10,java.util.concurrent.TimeUnit.SECONDS);var secondReceipt=second.get(10,java.util.concurrent.TimeUnit.SECONDS);assertTrue(secondReceipt.createdAt().isAfter(firstReceipt.createdAt()));assertEquals(1,readState.unreadCount(aliceIdentity,room).orElseThrow());}finally{release.countDown();}}
   try(var c=core.getConnection();var st=c.createStatement()){st.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','tenant','order-race','alice',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE),('https://msgflow.local','tenant','order-race','bob',TIMESTAMP '2026-01-01 00:00:00',FALSE,TRUE)");}
   var start=new java.util.concurrent.CountDownLatch(1);var ordered=new com.yunect.msgflow.core.JdbcMessageWriter(core,java.time.Clock.fixed(fixed,java.time.ZoneOffset.UTC),true,false,true);
   try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){var left=pool.submit(()->{start.await();return ordered.send(aliceIdentity,"order-race","left","left").orElseThrow();});var right=pool.submit(()->{start.await();return ordered.send(bobIdentity,"order-race","right","right").orElseThrow();});start.countDown();var a=left.get(15,java.util.concurrent.TimeUnit.SECONDS);var b=right.get(15,java.util.concurrent.TimeUnit.SECONDS);assertNotEquals(a.createdAt(),b.createdAt());}


  }finally{stopServer(process,containerName);}
 }
 private static void stopServer(Process process,String containerName)throws Exception{
  if(containerName!=null){
   var stop=new ProcessBuilder("docker","stop","--time","10",containerName).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
   assertTrue(stop.waitFor(20,java.util.concurrent.TimeUnit.SECONDS),"Container stop timed out");
  }else process.destroy();
  if(!process.waitFor(20,java.util.concurrent.TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor();}
 }
 static final class Browser {
  final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);final HttpClient client=HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(2)).build();final String base;
  Browser(int port){base="http://127.0.0.1:"+port;}
  HttpResponse<String> get(String path)throws Exception{return client.send(HttpRequest.newBuilder(URI.create(base+path)).GET().build(),HttpResponse.BodyHandlers.ofString());}
  HttpResponse<String> login(String user)throws Exception{return post("/api/local-login","{\"username\":\""+user+"\",\"password\":\"temporary-password-123\"}");}
  HttpResponse<String> post(String path,String body)throws Exception{return send("POST",path,body,false,null);}
  HttpResponse<String> securePost(String path,String body)throws Exception{return send("POST",path,body,true,null);}
  HttpResponse<String> put(String path,String body)throws Exception{return send("PUT",path,body,false,null);}
  HttpResponse<String> productPost(String path,String body,String key)throws Exception{return send("POST",path,body,true,key);}
  HttpResponse<String> send(String method,String path,String body,boolean secure,String key)throws Exception{
   var request=HttpRequest.newBuilder(URI.create(base+path)).header("Content-Type","application/json");
   if(secure)request.header("X-Forwarded-Proto","https");if(key!=null)request.header("X-API-Key",key);else{String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();request.header("X-CSRF-TOKEN",csrf);}
   return client.send(request.method(method,HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
  }
 }
}
