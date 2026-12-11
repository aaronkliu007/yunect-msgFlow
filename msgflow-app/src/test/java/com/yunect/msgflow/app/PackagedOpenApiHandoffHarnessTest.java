package com.yunect.msgflow.app;

import java.io.InputStreamReader;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;
import javax.sql.DataSource;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;
import static org.junit.jupiter.api.Assertions.*;

/** Runs the packaged msgFlow process against disposable, separately owned MySQL databases. */
@EnabledIfSystemProperty(named="msgflow.packaged-open-api-harness",matches="true")
class PackagedOpenApiHandoffHarnessTest {
 static final String KEY="temporary-cross-product-key-123456";
 private DataSource source(String prefix,String name){
  String url=System.getenv(prefix+"_URL");if(url==null||!url.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/"+name+"(?:\\?.*)?"))throw new IllegalArgumentException("expected isolated test database");
  return new DriverManagerDataSource(url,System.getenv(prefix+"_USER"),System.getenv(prefix+"_PASSWORD"));
 }
 private void migrate(DataSource source,String module,String... files)throws Exception{
  String directory=System.getenv("MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY");
  try(var c=source.getConnection()){
   if(directory!=null&&!directory.isBlank()){
    if(!List.of("identity","core","workflow").contains(module))throw new IllegalArgumentException("Invalid module");
    Path file=Path.of(directory,module+".sql");assertTrue(Files.isRegularFile(file),"Bundled schema is missing");
    try(var in=Files.newBufferedReader(file,StandardCharsets.UTF_8)){RunScript.execute(c,in);}
   }else for(String name:files)try(var in=getClass().getResourceAsStream("/db/"+module+"/mysql/"+name)){assertNotNull(in);RunScript.execute(c,new InputStreamReader(in,StandardCharsets.UTF_8));}
  }
 }
 record RunningProduct(Process process,String containerName) { }
 private RunningProduct startPackaged(Path dir,String host,int port)throws Exception{
  Path jar=Path.of("target","msgflow-app-0.1.0-SNAPSHOT.jar").toAbsolutePath();assertTrue(Files.isRegularFile(jar),"build msgFlow package first");
  var javaExecutable=Path.of(System.getProperty("java.home"),"bin","java.exe").toString();
  var command=new ArrayList<String>();command.add(javaExecutable);
  if("true".equals(System.getenv("MSGFLOW_TEST_DIRECT_API"))){
   command.add("-Djavax.net.ssl.trustStore="+Objects.requireNonNull(System.getenv("MSGFLOW_CROSS_TRUSTSTORE")));
   command.add("-Djavax.net.ssl.trustStorePassword=temporary-test-password");command.add("-Djavax.net.ssl.trustStoreType=PKCS12");
  }
  command.add("-jar");command.add(jar.toString());var builder=new ProcessBuilder(command);
  builder.redirectErrorStream(true);builder.redirectOutput(dir.resolve("msgflow-packaged.log").toFile());var e=builder.environment();
  e.put("SERVER_ADDRESS",host);e.put("SERVER_PORT",String.valueOf(port));e.put("SERVER_SSL_ENABLED","true");e.put("SERVER_SSL_KEY_STORE",System.getenv("MSGFLOW_CROSS_KEYSTORE"));e.put("SERVER_SSL_KEY_STORE_PASSWORD","temporary-test-password");e.put("SERVER_SSL_KEY_STORE_TYPE","PKCS12");
  e.put("SPRING_DATASOURCE_URL",System.getenv("MSGFLOW_LOCAL_TEST_CORE_URL"));e.put("SPRING_DATASOURCE_USERNAME",System.getenv("MSGFLOW_LOCAL_TEST_CORE_USER"));e.put("SPRING_DATASOURCE_PASSWORD",System.getenv("MSGFLOW_LOCAL_TEST_CORE_PASSWORD"));
  e.put("MSGFLOW_ACCOUNTS_STORAGE_ENABLED","true");e.put("MSGFLOW_ACCOUNTS_STORAGE_URL",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_URL"));e.put("MSGFLOW_ACCOUNTS_STORAGE_USERNAME",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_USER"));e.put("MSGFLOW_ACCOUNTS_STORAGE_PASSWORD",System.getenv("MSGFLOW_LOCAL_TEST_ACCOUNT_PASSWORD"));
  e.put("MSGFLOW_WORKFLOW_STORAGE_ENABLED","true");e.put("MSGFLOW_WORKFLOW_STORAGE_URL",System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_URL"));e.put("MSGFLOW_WORKFLOW_STORAGE_USERNAME",System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_USER"));e.put("MSGFLOW_WORKFLOW_STORAGE_PASSWORD",System.getenv("MSGFLOW_TEST_WORKFLOW_MYSQL_PASSWORD"));
  e.put("MSGFLOW_ACCOUNTS_ENABLED","true");e.put("MSGFLOW_ACCOUNTS_TENANT_ID","chat-tenant");e.put("MSGFLOW_CORE_STORAGE_ENABLED","true");e.put("MSGFLOW_CORE_DIRECTORY_ENABLED","true");e.put("MSGFLOW_CORE_DIRECT_ENABLED","true");e.put("MSGFLOW_CORE_GROUP_ENABLED","true");e.put("MSGFLOW_CORE_READ_STATE_ENABLED","true");e.put("MSGFLOW_CORE_REPLIES_ENABLED","true");e.put("MSGFLOW_CORE_MENTIONS_ENABLED","true");e.put("MSGFLOW_DIRECTORY_ADMINISTRATORS","chat-tenant:alice");
  e.put("MSGFLOW_MODULES_WORKFLOW_ENABLED","true");e.put("MSGFLOW_MODULES_WORKFLOW_OPEN_GRANTS_ENABLED","true");e.put("MSGFLOW_OPENAPI_ENABLED","true");e.put("MSGFLOW_OPENAPI_CLIENT_ID","devflow");e.put("MSGFLOW_OPENAPI_TENANT_ID","chat-tenant");e.put("MSGFLOW_OPENAPI_CLIENT_ORIGIN",System.getenv("MSGFLOW_CROSS_CLIENT_ORIGIN"));e.put("MSGFLOW_OPENAPI_KEY_HASH",new Pbkdf2PasswordHasher().hash(KEY.toCharArray()));
  if("true".equals(System.getenv("MSGFLOW_TEST_REQUIREMENT_E2E")))e.put("MSGFLOW_MODULES_WORKFLOW_OBJECT_LINKS_ENABLED","true");
  if("true".equals(System.getenv("MSGFLOW_TEST_DIRECT_API"))){String address=Objects.requireNonNull(System.getenv("MSGFLOW_CROSS_HOST"));e.put("MSGFLOW_DEVFLOW_APIKEY_ENABLED","true");e.put("MSGFLOW_DEVFLOW_ORIGIN","https://"+address+":18445");e.put("MSGFLOW_DEVFLOW_NETWORKS",address+"/32");e.put("MSGFLOW_DEVFLOW_WEB_ORIGIN",System.getenv("MSGFLOW_CROSS_CLIENT_ORIGIN"));}
  String image=System.getenv("MSGFLOW_TEST_CONTAINER_IMAGE"),name=null;
  if(image!=null&&!image.isBlank()){
   String network=Objects.requireNonNull(System.getenv("MSGFLOW_TEST_CONTAINER_NETWORK"));
   name="msgflow-cross-"+UUID.randomUUID().toString().replace("-","");
   e.put("SERVER_ADDRESS","0.0.0.0");e.put("SERVER_PORT","8080");e.put("SERVER_SSL_KEY_STORE","/test/server.p12");
   if("true".equals(System.getenv("MSGFLOW_TEST_DIRECT_API"))){
    e.put("JAVA_TOOL_OPTIONS","-Djava.net.preferIPv4Stack=true -Djavax.net.ssl.trustStore=/test/trust.p12 -Djavax.net.ssl.trustStorePassword=temporary-test-password -Djavax.net.ssl.trustStoreType=PKCS12");
    var lookup=new ProcessBuilder("docker","run","--rm","--network",network,"--entrypoint","getent",image,"ahostsv4","host.docker.internal").redirectErrorStream(true).start();
    boolean finished=lookup.waitFor(20,java.util.concurrent.TimeUnit.SECONDS);
    if(!finished){lookup.destroyForcibly();lookup.waitFor();}
    assertTrue(finished&&lookup.exitValue()==0,"Cannot resolve test host gateway");
    String output=new String(lookup.getInputStream().readAllBytes(),StandardCharsets.UTF_8).trim();
    String gateway=output.split("\\s+")[0];assertTrue(InetAddress.getByName(gateway) instanceof Inet4Address,"Expected an IPv4 test gateway");
    e.put("MSGFLOW_DEVFLOW_ORIGIN","https://host.docker.internal:18445");e.put("MSGFLOW_DEVFLOW_NETWORKS",gateway+"/32");
   }
   for(String url:List.of("SPRING_DATASOURCE_URL","MSGFLOW_ACCOUNTS_STORAGE_URL","MSGFLOW_WORKFLOW_STORAGE_URL"))
    e.put(url,e.get(url).replaceFirst("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/","jdbc:mysql://mysql:3306/"));
   var names=List.of("SERVER_ADDRESS","SERVER_PORT","SERVER_SSL_ENABLED","SERVER_SSL_KEY_STORE","SERVER_SSL_KEY_STORE_PASSWORD","SERVER_SSL_KEY_STORE_TYPE",
    "SPRING_DATASOURCE_URL","SPRING_DATASOURCE_USERNAME","SPRING_DATASOURCE_PASSWORD","MSGFLOW_ACCOUNTS_STORAGE_ENABLED","MSGFLOW_ACCOUNTS_STORAGE_URL","MSGFLOW_ACCOUNTS_STORAGE_USERNAME","MSGFLOW_ACCOUNTS_STORAGE_PASSWORD",
    "MSGFLOW_WORKFLOW_STORAGE_ENABLED","MSGFLOW_WORKFLOW_STORAGE_URL","MSGFLOW_WORKFLOW_STORAGE_USERNAME","MSGFLOW_WORKFLOW_STORAGE_PASSWORD","MSGFLOW_ACCOUNTS_ENABLED","MSGFLOW_ACCOUNTS_TENANT_ID",
    "MSGFLOW_CORE_STORAGE_ENABLED","MSGFLOW_CORE_DIRECTORY_ENABLED","MSGFLOW_CORE_DIRECT_ENABLED","MSGFLOW_CORE_GROUP_ENABLED","MSGFLOW_CORE_READ_STATE_ENABLED","MSGFLOW_CORE_REPLIES_ENABLED","MSGFLOW_CORE_MENTIONS_ENABLED","MSGFLOW_DIRECTORY_ADMINISTRATORS",
    "MSGFLOW_MODULES_WORKFLOW_ENABLED","MSGFLOW_MODULES_WORKFLOW_OPEN_GRANTS_ENABLED","MSGFLOW_MODULES_WORKFLOW_OBJECT_LINKS_ENABLED","MSGFLOW_OPENAPI_ENABLED","MSGFLOW_OPENAPI_CLIENT_ID","MSGFLOW_OPENAPI_TENANT_ID","MSGFLOW_OPENAPI_CLIENT_ORIGIN","MSGFLOW_OPENAPI_KEY_HASH",
    "MSGFLOW_DEVFLOW_APIKEY_ENABLED","MSGFLOW_DEVFLOW_ORIGIN","MSGFLOW_DEVFLOW_NETWORKS","MSGFLOW_DEVFLOW_WEB_ORIGIN","JAVA_TOOL_OPTIONS");
   var args=new ArrayList<String>(List.of("docker","run","--rm","--name",name,"--network",network,"--read-only","--tmpfs","/tmp:rw,noexec,nosuid,size=64m","-p",host+":"+port+":8080","--mount","type=bind,src="+dir.toAbsolutePath()+",dst=/test,readonly"));
   for(String envName:names)if(e.containsKey(envName)){args.add("-e");args.add(envName);}
   args.add(image);var containerBuilder=new ProcessBuilder(args);containerBuilder.environment().putAll(e);
   containerBuilder.redirectErrorStream(true);containerBuilder.redirectOutput(dir.resolve("msgflow-packaged.log").toFile());builder=containerBuilder;
  }
  return new RunningProduct(builder.start(),name);
 }
 @Test void servePackagedProductUntilBrowserFinishes() throws Exception {
  Path dir=Path.of(System.getenv("MSGFLOW_CROSS_DIR"));String host=System.getenv("MSGFLOW_CROSS_HOST");assertTrue(Files.isDirectory(dir));
  var accounts=source("MSGFLOW_LOCAL_TEST_ACCOUNT","msgflow_account_test");var core=source("MSGFLOW_LOCAL_TEST_CORE","msgflow_test");var workflow=source("MSGFLOW_TEST_WORKFLOW_MYSQL","msgflow_workflow_test");
  migrate(accounts,"identity","V1__account.sql","V2__account_audit.sql","V3__account_administrator.sql","V4__bootstrap.sql");
  migrate(core,"core","V1__message_read_model.sql","V2__direct_conversation.sql","V3__employee_directory.sql","V4__directory_roles.sql","V5__directory_audit.sql","V7__group_conversation.sql","V8__message_read_state.sql","V9__message_order.sql","V10__message_reply.sql","V11__message_mentions.sql");
  migrate(workflow,"workflow","V1__discussion_link.sql","V3__work_item_card.sql","V4__external_discussion_link.sql","V5__discussion_grant.sql","V6__external_object_discussion.sql");
  if(System.getenv("MSGFLOW_TEST_BUNDLE_SCHEMA_DIRECTORY")!=null)Files.writeString(dir.resolve("bundle-schema-applied.txt"),"identity,core,workflow\n",StandardOpenOption.CREATE_NEW);
  boolean onboard="true".equals(System.getenv("MSGFLOW_TEST_ONBOARDING"));
  if(onboard){new com.yunect.msgflow.identity.JdbcIdentityBootstrap(accounts,new Pbkdf2PasswordHasher()).create(new com.yunect.msgflow.identity.api.AccountManagement.Actor("https://msgflow.local","chat-tenant","alice"),"alice","temporary-password-123".toCharArray());}
  else try(var c=accounts.getConnection();var s=c.prepareStatement("INSERT INTO msgflow_identity_account VALUES ('chat-tenant',?,?,?,TRUE,0)")){
   var hash=new Pbkdf2PasswordHasher().hash("temporary-password-123".toCharArray());for(String user:List.of("alice","bob","charlie","dave")){s.setString(1,user);s.setString(2,user);s.setString(3,hash);s.executeUpdate();}
  }
  if(!onboard)try(var c=core.getConnection();var s=c.createStatement()){
   s.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','chat-tenant','room','alice',CURRENT_TIMESTAMP,TRUE,TRUE)");
   if("true".equals(System.getenv("MSGFLOW_TEST_DIRECT_API")))s.execute("INSERT INTO msgflow_core_membership VALUES ('https://msgflow.local','chat-tenant','room','bob',CURRENT_TIMESTAMP,TRUE,TRUE)");
   if(!onboard&&"true".equals(System.getenv("MSGFLOW_TEST_GROUP_LEAVE"))){
    s.execute("INSERT INTO msgflow_core_group VALUES ('https://msgflow.local','chat-tenant','room','项目讨论','alice')");
    if(!"true".equals(System.getenv("MSGFLOW_BROWSER_CHAT_TEST")))for(String user:List.of("alice","bob","charlie","dave"))s.execute("INSERT INTO msgflow_core_employee VALUES ('https://msgflow.local','chat-tenant','"+user+"','"+user+"','研发',TRUE,1)");
   }
   s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','chat-tenant','room','one',CURRENT_TIMESTAMP,'实际讨论内容','alice')");
   s.execute("INSERT INTO msgflow_core_message VALUES ('https://msgflow.local','chat-tenant','room','two',CURRENT_TIMESTAMP,'另一条讨论','alice')");
   if(!onboard&&"true".equals(System.getenv("MSGFLOW_BROWSER_CHAT_TEST")))for(String user:List.of("alice","bob","charlie","dave"))s.execute("INSERT INTO msgflow_core_employee VALUES ('https://msgflow.local','chat-tenant','"+user+"','"+user+"','研发',TRUE,1)");
  }
  int port;try(var socket=new ServerSocket(0,0,InetAddress.getByName(host))){port=socket.getLocalPort();}
  RunningProduct product=startPackaged(dir,host,port);Process process=product.process();
  try {
  var ks=KeyStore.getInstance("PKCS12");try(var in=Files.newInputStream(Path.of(System.getenv("MSGFLOW_CROSS_KEYSTORE")))){ks.load(in,"temporary-test-password".toCharArray());}
  var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());tm.init(ks);var ssl=SSLContext.getInstance("TLS");ssl.init(null,tm.getTrustManagers(),null);
  var cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);var http=HttpClient.newBuilder().cookieHandler(cookies).sslContext(ssl).build();String origin="https://"+host+":"+port;
  boolean ready=false;long startDeadline=System.nanoTime()+Duration.ofSeconds(60).toNanos();while(process.isAlive()&&System.nanoTime()<startDeadline){try{if(http.send(HttpRequest.newBuilder(URI.create(origin+"/api/csrf")).timeout(Duration.ofSeconds(2)).GET().build(),HttpResponse.BodyHandlers.discarding()).statusCode()==204){ready=true;break;}}catch(java.io.IOException ignored){}Thread.sleep(200);}assertTrue(ready,"packaged msgFlow did not start; see msgflow-packaged.log");
  String csrf=cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("XSRF-TOKEN")).findFirst().orElseThrow().getValue();
  var login=HttpRequest.newBuilder(URI.create(origin+"/api/local-login")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"alice\",\"password\":\"temporary-password-123\"}")).build();
  assertEquals(204,http.send(login,HttpResponse.BodyHandlers.discarding()).statusCode());
  var grant=UUID.randomUUID();String secret="grant1-"+UUID.randomUUID();String body="{\"id\":\""+grant+"\",\"secret\":\""+secret+"\",\"messageIds\":[\"one\"],\"text\":\"交接整理内容\"}";
  var create=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(body)).build();
  if(!onboard)assertEquals(204,http.send(create,HttpResponse.BodyHandlers.discarding()).statusCode());
  var newGrant=UUID.randomUUID();String newSecret="grant1-"+UUID.randomUUID();String newBody="{\"id\":\""+newGrant+"\",\"secret\":\""+newSecret+"\",\"messageIds\":[\"one\"],\"text\":\"重新授权的讨论\"}";
  var createAgain=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(newBody)).build();
  if(!onboard)assertEquals(204,http.send(createAgain,HttpResponse.BodyHandlers.discarding()).statusCode());
  var conflictGrant=UUID.randomUUID();String conflictSecret="grant1-"+UUID.randomUUID();String conflictBody="{\"id\":\""+conflictGrant+"\",\"secret\":\""+conflictSecret+"\",\"messageIds\":[\"two\"],\"text\":\"另一条讨论\"}";
  var createConflict=HttpRequest.newBuilder(URI.create(origin+"/api/conversations/room/discussion-grants")).header("Content-Type","application/json").header("X-CSRF-TOKEN",csrf).POST(HttpRequest.BodyPublishers.ofString(conflictBody)).build();if(!onboard)assertEquals(204,http.send(createConflict,HttpResponse.BodyHandlers.discarding()).statusCode());
  String metadata=tools.jackson.databind.json.JsonMapper.shared().writeValueAsString(Map.of("origin",origin,"grant",grant.toString(),"secret",secret,"newGrant",newGrant.toString(),"newSecret",newSecret,"conflictGrant",conflictGrant.toString(),"conflictSecret",conflictSecret,"key",KEY));
  Files.writeString(dir.resolve("ready.tmp"),metadata,StandardOpenOption.CREATE_NEW);
  Files.move(dir.resolve("ready.tmp"),dir.resolve("ready.json"),StandardCopyOption.ATOMIC_MOVE);
  long deadline=System.nanoTime()+Duration.ofMinutes(5).toNanos();while(!Files.exists(dir.resolve("done"))&&System.nanoTime()<deadline){
   if(Files.deleteIfExists(dir.resolve("revoke-alice"))){try(var c=core.getConnection();var s=c.prepareStatement("UPDATE msgflow_core_membership SET active=FALSE WHERE issuer=? AND tenant_id=? AND conversation_id=? AND subject_id=?")){s.setString(1,"https://msgflow.local");s.setString(2,"chat-tenant");s.setString(3,"room");s.setString(4,"alice");assertEquals(1,s.executeUpdate());}Files.writeString(dir.resolve("alice-revoked"),"done",StandardOpenOption.CREATE_NEW);}
   Thread.sleep(200);
  }
  assertTrue(Files.exists(dir.resolve("done")),"consumer did not finish");
  } finally {
   if(product.containerName()!=null){var stop=new ProcessBuilder("docker","stop","--time","10",product.containerName()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();assertTrue(stop.waitFor(20,java.util.concurrent.TimeUnit.SECONDS),"Container stop timed out");}
   else process.destroy();
   if(!process.waitFor(20,java.util.concurrent.TimeUnit.SECONDS)){process.destroyForcibly();process.waitFor();}
  }
 }
}
