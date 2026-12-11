package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.JdbcIdentityBootstrap;
import com.yunect.msgflow.identity.api.AccountManagement;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** Packaged local chat works without any other product or external IM. */
@EnabledIfSystemProperty(named="msgflow.packaged-standalone-test",matches="true")
class PackagedStandaloneChatNetworkTest {
 private static DataSource source(String kind,String expected){
  String url=System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_URL");
  if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/"+expected+"(?:\\?.*)?"))throw new IllegalArgumentException("Expected isolated test database");
  return new DriverManagerDataSource(url,System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_USER"),System.getenv("MSGFLOW_LOCAL_TEST_"+kind+"_PASSWORD"));
 }
 private void migrate(DataSource source,String module,String... files)throws Exception{
  try(var c=source.getConnection()){for(String name:files)try(var in=getClass().getResourceAsStream("/db/"+module+"/mysql/"+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}}
 }
 @Test void localAccountsAndMessagesSurviveRestartWithoutOptionalServices() throws Exception {
  var core=source("CORE","msgflow_test");var accounts=source("ACCOUNT","msgflow_account_test");
  migrate(accounts,"identity","V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql");
  migrate(core,"core","V1__message_read_model.sql","V2__direct_conversation.sql","V3__employee_directory.sql","V4__directory_roles.sql","V5__directory_audit.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql");
  new JdbcIdentityBootstrap(accounts,new Pbkdf2PasswordHasher()).create(new AccountManagement.Actor("https://msgflow.local","tenant","alice"),"alice","temporary-password-123".toCharArray());
  int port;try(var socket=new ServerSocket(0,0,InetAddress.getByName("127.0.0.1"))){port=socket.getLocalPort();}
  var jar=Path.of("target","msgflow-app-0.1.0-SNAPSHOT.jar").toAbsolutePath();assertTrue(Files.isRegularFile(jar));
  var builder=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin","java.exe").toString(),"-jar",jar.toString());
  builder.redirectErrorStream(true);builder.redirectOutput(Path.of("target","standalone-chat-test.log").toFile());var env=builder.environment();
  env.keySet().removeIf(name->name.startsWith("MSGFLOW_")||name.startsWith("YUN_OIDC_")||name.startsWith("SPRING_DATASOURCE_")||name.startsWith("SERVER_"));
  env.put("SERVER_PORT",String.valueOf(port));env.put("SERVER_FORWARD_HEADERS_STRATEGY","framework");env.put("MSGFLOW_SESSION_COOKIE_SECURE","false");env.put("YUN_OIDC_MODE","off");
  for(String part:List.of("URL","USER","PASSWORD")){
   env.put(switch(part){case "USER"->"SPRING_DATASOURCE_USERNAME";default->"SPRING_DATASOURCE_"+part;},System.getenv("MSGFLOW_LOCAL_TEST_CORE_"+part));
   env.put(switch(part){case "USER"->"MSGFLOW_ACCOUNTS_STORAGE_USERNAME";default->"MSGFLOW_ACCOUNTS_STORAGE_"+part;},System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_"+part));
  }
  env.put("MSGFLOW_ACCOUNTS_STORAGE_ENABLED","true");env.put("MSGFLOW_ACCOUNTS_ENABLED","true");env.put("MSGFLOW_ACCOUNTS_TENANT_ID","tenant");
  env.put("MSGFLOW_CORE_STORAGE_ENABLED","true");env.put("MSGFLOW_CORE_DIRECTORY_ENABLED","true");env.put("MSGFLOW_CORE_DIRECT_ENABLED","true");env.put("MSGFLOW_CORE_GROUP_ENABLED","true");
  env.put("MSGFLOW_CORE_READ_STATE_ENABLED","true");env.put("MSGFLOW_CORE_REPLIES_ENABLED","true");env.put("MSGFLOW_CORE_MENTIONS_ENABLED","true");env.put("MSGFLOW_DIRECTORY_ADMINISTRATORS","tenant:alice");
  Process process=builder.start();
  try{
   var alice=new PackagedTrialNetworkTest.Browser(port);var bob=new PackagedTrialNetworkTest.Browser(port);awaitReady(process,alice);
   assertEquals(401,alice.get("/api/workflow/capability").statusCode());
   assertEquals(204,alice.login("alice").statusCode());assertEquals(200,alice.get("/").statusCode());
   var workflow=alice.get("/api/workflow/capability");assertEquals(200,workflow.statusCode());assertFalse(tools.jackson.databind.json.JsonMapper.shared().readTree(workflow.body()).get("available").asBoolean());
   assertEquals(404,alice.get("/api/devflow/open/capability").statusCode());assertEquals(404,alice.get("/api/discussion-grants/capability").statusCode());
   var im=alice.get("/api/im/capability");assertEquals(200,im.statusCode());assertFalse(tools.jackson.databind.json.JsonMapper.shared().readTree(im.body()).get("available").asBoolean());
   assertEquals(204,alice.securePost("/api/accounts","{\"loginName\":\"bob\",\"subjectId\":\"bob\",\"password\":\"temporary-password-123\"}").statusCode());
   for(String name:List.of("alice","bob","charlie"))assertEquals(200,alice.put("/api/directory/employees","{\"subjectId\":\""+name+"\",\"displayName\":\""+name+"\",\"organization\":\"Team\",\"enabled\":true,\"version\":0}").statusCode());
   assertEquals(204,bob.get("/api/csrf").statusCode());assertEquals(204,bob.login("bob").statusCode());
   var opened=alice.post("/api/direct-conversations","{\"targetSubjectId\":\"bob\"}");assertEquals(200,opened.statusCode());
   String room=tools.jackson.databind.json.JsonMapper.shared().readTree(opened.body()).get("conversationId").asString(),id=UUID.randomUUID().toString();
   assertEquals(200,alice.post("/api/conversations/"+room+"/messages","{\"messageId\":\""+id+"\",\"content\":\"独立聊天\"}").statusCode());
   assertTrue(bob.get("/api/conversations/"+room+"/messages/"+id).body().contains("独立聊天"));
   var groupResult=alice.post("/api/group-conversations","{\"operationId\":\""+UUID.randomUUID()+"\",\"name\":\"试用群\",\"memberIds\":[\"bob\",\"charlie\"]}");assertEquals(200,groupResult.statusCode());
   String group=tools.jackson.databind.json.JsonMapper.shared().readTree(groupResult.body()).get("conversationId").asString(),mention=UUID.randomUUID().toString();String input="{\"messageId\":\""+mention+"\",\"content\":\"@bob 请核对\",\"recipients\":[\"bob\"]}";
   assertEquals(200,alice.post("/api/conversations/"+group+"/mentioned-messages",input).statusCode());assertEquals(200,alice.post("/api/conversations/"+group+"/mentioned-messages",input).statusCode());assertTrue(bob.get("/api/mentions?limit=20").body().contains(mention));assertEquals(1,tools.jackson.databind.json.JsonMapper.shared().readTree(bob.get("/api/mentions/unread-count").body()).get("count").asInt());
   process.destroy();assertTrue(process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS));process=builder.start();
   alice=new PackagedTrialNetworkTest.Browser(port);bob=new PackagedTrialNetworkTest.Browser(port);awaitReady(process,alice);
   assertEquals(204,alice.login("alice").statusCode());assertEquals(204,bob.get("/api/csrf").statusCode());assertEquals(204,bob.login("bob").statusCode());
   assertTrue(bob.get("/api/conversations/"+room+"/messages/"+id).body().contains("独立聊天"));
   assertTrue(bob.get("/api/mentions?limit=20").body().contains(mention));assertEquals(204,alice.post("/api/group-conversations/"+group+"/members/remove","{\"subjectId\":\"bob\"}").statusCode());assertFalse(bob.get("/api/mentions?limit=20").body().contains(mention));assertEquals(0,tools.jackson.databind.json.JsonMapper.shared().readTree(bob.get("/api/mentions/unread-count").body()).get("count").asInt());
   assertEquals(204,bob.post("/logout","{}").statusCode());assertEquals(401,bob.get("/api/identity/me").statusCode());
  }finally{process.destroy();if(!process.waitFor(10,java.util.concurrent.TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor();}}
 }
 private static void awaitReady(Process process,PackagedTrialNetworkTest.Browser browser)throws Exception{
  long deadline=System.nanoTime()+Duration.ofSeconds(60).toNanos();while(process.isAlive()&&System.nanoTime()<deadline){try{if(browser.get("/api/csrf").statusCode()==204)return;}catch(Exception ignored){}Thread.sleep(200);}
  fail("Packaged standalone server did not start; see target/standalone-chat-test.log");
 }
}
