package com.yunect.msgflow.app;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.UUID;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.h2.jdbcx.JdbcDataSource;
import org.h2.tools.RunScript;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "yun.oidc.mode=resource-server", "yun.oidc.issuer=https://identity.example.test",
    "yun.oidc.audience=msgflow-api", "yun.oidc.jwk-set-uri=https://identity.example.test/oauth2/jwks",
    "msgflow.identity.introspection-uri=https://identity.example.test/oauth2/introspect",
    "msgflow.identity.introspection-client-id=test-client", "msgflow.identity.introspection-client-secret=test-secret",
    "msgflow.core.storage.enabled=true", "msgflow.im.credentials.enabled=true"})
@Import(IdentityHttpTest.TestJwks.class)
class IdentityHttpTest {
    @LocalServerPort int port;
    @Autowired Status status;
    @Autowired DataSource dataSource;
    private static final RSAKey KEY = makeKey();
    private final HttpClient client = HttpClient.newHttpClient();

    @BeforeEach void resetStatus() { status.active.set(true); status.unavailable.set(false); }

    @Test void imCredentialEndpointUsesAuthenticatedActorAndRejectsRevokedSessions() throws Exception {
        String path="/api/im/credentials";
        assertEquals(401,message("POST",path,null,"{}").statusCode());
        assertEquals(403,message("POST",path,jwt(false,"msgflow-api","at+jwt",false),"{}").statusCode());
        var token=jwt(true,"msgflow-api","at+jwt",false);
        var response=message("POST",path,token,"{\"subjectId\":\"peer\",\"tenantId\":\"other\"}");
        assertEquals(200,response.statusCode());assertTrue(response.body().contains("tenant-employee"));assertFalse(response.body().contains("other-peer"));
        assertTrue(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        status.active.set(false);assertEquals(401,message("POST",path,token,"{}").statusCode());
    }

    @Test void protectsIdentityAndDistinguishesEmployeeFromMachine() throws Exception {
        assertEquals(401, get(null).statusCode());
        assertEquals(401, get("invalid").statusCode());
        assertEquals(401, get(jwt(true, "other-api", "at+jwt", false)).statusCode());
        assertEquals(401, get(jwt(true, "msgflow-api", "JWT", false)).statusCode());
        assertEquals(401, get(jwt(true, "msgflow-api", "at+jwt", true)).statusCode());
        var person = get(jwt(true, "msgflow-api", "at+jwt", false));
        assertEquals(200, person.statusCode());
        assertTrue(person.body().contains("employee"));
        assertTrue(person.body().contains("tenant"));
        assertFalse(person.body().contains("session-secret"));
        assertEquals(403, get(jwt(false, "msgflow-api", "at+jwt", false)).statusCode());
        String existing = jwt(true, "msgflow-api", "at+jwt", false);
        assertEquals(200, get(existing).statusCode());
        status.active.set(false);
        assertEquals(401, get(existing).statusCode(), "revocation is checked even while the JWT remains valid");
        status.active.set(true);
        status.unavailable.set(true);
        var unavailable = get(existing);
        assertTrue(unavailable.statusCode() >= 500, "Identity outage must fail closed");
        assertFalse(unavailable.body().contains("test-secret"));
    }
    @Test void messageWritesUseOnlyVerifiedIdentityAndRespectRevocation() throws Exception {
        try (var c = dataSource.getConnection(); var statement = c.createStatement()) {
            statement.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','room','employee', TIMESTAMP '2020-01-01 00:00:00', FALSE, TRUE)");
        }
        var token = jwt(true, "msgflow-api", "at+jwt", false);
        var otherTenant = jwtWithTenant("different-tenant");
        assertEquals(401, message("GET", "/api/conversations/room/messages/m1", null, null).statusCode());
        assertEquals(404, message("POST", "/api/conversations/room/messages", otherTenant, "{\"messageId\":\"m1\",\"content\":\"hello\"}").statusCode());
        var created = message("POST", "/api/conversations/room/messages", token, "{\"messageId\":\"m1\",\"content\":\"hello\",\"subjectId\":\"other\"}");
        assertEquals(200, created.statusCode());
        try (var c = dataSource.getConnection(); var statement = c.createStatement();
             var result = statement.executeQuery("SELECT sender_subject_id FROM msgflow_core_message WHERE message_id='m1'")) {
            assertTrue(result.next()); assertEquals("employee", result.getString(1));
        }
        var again = message("POST", "/api/conversations/room/messages", token, "{\"messageId\":\"m1\",\"content\":\"hello\"}");
        assertEquals(200, again.statusCode()); assertEquals(created.body(), again.body());
        assertEquals(409, message("POST", "/api/conversations/room/messages", token, "{\"messageId\":\"m1\",\"content\":\"changed\"}").statusCode());
        var fetched = message("GET", "/api/conversations/room/messages/m1", token, null);
        assertEquals(200, fetched.statusCode()); assertTrue(fetched.body().contains("hello"));
        try (var c = dataSource.getConnection(); var statement = c.createStatement()) {
            statement.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='room'");
        }
        assertEquals(404, message("GET", "/api/conversations/room/messages/m1", token, null).statusCode());
        assertEquals(404, message("POST", "/api/conversations/room/messages", token, "{\"messageId\":\"m2\",\"content\":\"hello\"}").statusCode());
    }
    @Test void twoEmployeesExchangeMessagesUntilOneIsRemoved() throws Exception {
        try (var c = dataSource.getConnection(); var s = c.createStatement()) {
            s.execute("INSERT INTO msgflow_core_membership VALUES ('https://identity.example.test','tenant','shared','employee', TIMESTAMP '2020-01-01 00:00:00', FALSE, TRUE), ('https://identity.example.test','tenant','shared','peer', TIMESTAMP '2020-01-01 00:00:00', FALSE, TRUE)");
        }
        var first = jwt(true, "msgflow-api", "at+jwt", false);
        var second = jwtForSubject("peer");
        var joined = message("GET", "/api/conversations", second, null);
        assertEquals(200, joined.statusCode()); assertTrue(joined.body().contains("shared"));
        assertTrue(joined.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        assertFalse(message("GET", "/api/conversations", jwtWithTenant("different-tenant"), null).body().contains("shared"));
        assertEquals(200, message("POST", "/api/conversations/shared/messages", first, "{\"messageId\":\"a\",\"content\":\"first\"}").statusCode());
        assertEquals(200, message("GET", "/api/conversations/shared/messages/a", second, null).statusCode());
        assertEquals(200, message("POST", "/api/conversations/shared/messages", second, "{\"messageId\":\"b\",\"content\":\"second\"}").statusCode());
        assertTrue(message("GET", "/api/conversations/shared/messages/b", first, null).body().contains("second"));
        var history = message("GET", "/api/conversations/shared/messages?limit=10", second, null);
        assertEquals(200, history.statusCode()); assertTrue(history.body().contains("first")); assertTrue(history.body().contains("second"));
        assertTrue(history.headers().firstValue("Cache-Control").orElse("").contains("no-store"));
        var page = message("GET", "/api/conversations/shared/messages?limit=1", second, null);
        var item = tools.jackson.databind.json.JsonMapper.shared().readTree(page.body()).get(0);
        String time = java.net.URLEncoder.encode(item.get("createdAt").asString(), StandardCharsets.UTF_8);
        String id = java.net.URLEncoder.encode(item.get("messageId").asString(), StandardCharsets.UTF_8);
        var older = message("GET", "/api/conversations/shared/messages?limit=1&beforeTime=" + time + "&beforeId=" + id, second, null);
        assertEquals(200, older.statusCode());
        assertNotEquals(item.get("messageId").asString(), tools.jackson.databind.json.JsonMapper.shared().readTree(older.body()).get(0).get("messageId").asString());
        assertEquals(400, message("GET", "/api/conversations/shared/messages?beforeId=a", second, null).statusCode());
        assertEquals(400, message("GET", "/api/conversations/shared/messages?beforeTime=invalid&beforeId=a", second, null).statusCode());
        assertEquals(400, message("GET", "/api/conversations/shared/messages?limit=101", second, null).statusCode());
        assertEquals(404, message("GET", "/api/conversations/shared/messages", jwtWithTenant("different-tenant"), null).statusCode());
        try (var c = dataSource.getConnection(); var s = c.createStatement()) { s.executeUpdate("UPDATE msgflow_core_membership SET active=FALSE WHERE conversation_id='shared' AND subject_id='peer'"); }
        assertFalse(message("GET", "/api/conversations", second, null).body().contains("shared"));
        assertEquals(404, message("GET", "/api/conversations/shared/messages", second, null).statusCode());
        assertEquals(404, message("GET", "/api/conversations/shared/messages/a", second, null).statusCode());
        assertEquals(404, message("POST", "/api/conversations/shared/messages", second, "{\"messageId\":\"c\",\"content\":\"hidden\"}").statusCode());
        assertEquals(200, message("GET", "/api/conversations/shared/messages/b", first, null).statusCode());
    }
    private HttpResponse<String> message(String method, String path, String token, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (token != null) builder.header("Authorization", "Bearer " + token);
        if (body == null) builder.GET(); else builder.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    private HttpResponse<String> get(String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/identity/me")).GET();
        if (token != null) builder.header("Authorization", "Bearer " + token);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
    static String jwt(boolean person, String audience, String type, boolean expired) throws Exception {
        return jwt(person, audience, type, expired, "tenant");
    }
    static String jwtWithTenant(String tenant) throws Exception {
        return jwt(true, "msgflow-api", "at+jwt", false, tenant);
    }
    static String jwtForSubject(String subject) throws Exception {
        return jwt(true, "msgflow-api", "at+jwt", false, "tenant", subject);
    }
    private static String jwt(boolean person, String audience, String type, boolean expired, String tenant) throws Exception {
        return jwt(person, audience, type, expired, tenant, "employee");
    }
    private static String jwt(boolean person, String audience, String type, boolean expired, String tenant, String subject) throws Exception {
        return jwt(person,audience,type,expired,tenant,subject,"desktop","session-secret");
    }
    static String jwtForClient(String audience,String clientId) throws Exception {return jwtForClient(audience,clientId,"session-secret");}
    static String jwtForClient(String audience,String clientId,String sid) throws Exception {return jwt(true,audience,"at+jwt",false,"tenant","employee",clientId,sid);}
    static String machineJwt(String clientId,String tenant,String scope) throws Exception {
        var now=Instant.now();
        var claims=new JWTClaimsSet.Builder().issuer("https://identity.example.test").audience("msgflow-api").subject(clientId)
                .claim("client_id",clientId).claim("tenant_id",tenant).claim("scope",scope).jwtID("machine-test")
                .issueTime(Date.from(now.minusSeconds(1))).expirationTime(Date.from(now.plusSeconds(120))).build();
        var token=new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType("at+jwt")).keyID(KEY.getKeyID()).build(),claims);
        token.sign(new RSASSASigner(KEY));return token.serialize();
    }
    private static String jwt(boolean person, String audience, String type, boolean expired, String tenant, String subject,String clientId,String sid) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer("https://identity.example.test").audience(audience)
                .subject(subject).claim("client_id", clientId).claim("tenant_id", tenant)
                .jwtID("test-id").issueTime(Date.from(now.minusSeconds(expired ? 240 : 1))).expirationTime(Date.from(now.plusSeconds(expired ? -120 : 120)));
        if (person) claims.claim("sid", sid);
        var token = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType(type)).keyID(KEY.getKeyID()).build(), claims.build());
        token.sign(new RSASSASigner(KEY));
        return token.serialize();
    }
    private static RSAKey makeKey() {
        try { return new RSAKeyGenerator(2048).keyID("http-test-key").generate(); }
        catch (Exception ex) { throw new IllegalStateException(ex); }
    }
    static class Status {
        final AtomicBoolean active = new AtomicBoolean(true);
        final AtomicBoolean unavailable = new AtomicBoolean(false);
    }
    @TestConfiguration(proxyBeanMethods = false)
    static class TestJwks {
        @Bean Status testStatus() { return new Status(); }
        @Bean com.yunect.msgflow.im.api.ImUserCredentials testImCredentials() {
            return actor->new com.yunect.msgflow.im.api.ImUserCredentials.Credential("test#app",actor.tenantId()+"-"+actor.subjectId(),"user-token",Instant.now().plusSeconds(300));
        }
        @Bean(name = "dataSource") DataSource testDataSource() throws Exception {
            String mysqlUrl = System.getenv("MSGFLOW_TEST_MYSQL_URL");
            DataSource source;
            String schema;
            if (mysqlUrl == null || mysqlUrl.isBlank()) {
                var h2 = new JdbcDataSource(); h2.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1"); source = h2;
                schema = "/db/core/V1__message_read_model.sql";
            } else {
                if (!mysqlUrl.matches("jdbc:mysql://127\\.0\\.0\\.1:[0-9]+/msgflow_test(?:\\?.*)?")) throw new IllegalArgumentException("Unexpected test database");
                var mysql = new DriverManagerDataSource(); mysql.setUrl(mysqlUrl); mysql.setUsername(System.getenv("MSGFLOW_TEST_MYSQL_USER")); mysql.setPassword(System.getenv("MSGFLOW_TEST_MYSQL_PASSWORD")); source = mysql;
                schema = "/db/core/mysql/V1__message_read_model.sql";
            }
            try (var c = source.getConnection(); var reader = new InputStreamReader(
                    getClass().getResourceAsStream(schema), StandardCharsets.UTF_8)) {
                RunScript.execute(c, reader);
            }
            return source;
        }
        @Bean TrustedOidcTransport testTransport(Status status) {
            var rest = new RestTemplate();
            var server = MockRestServiceServer.bindTo(rest).build();
            server.expect(manyTimes(), requestTo("https://identity.example.test/oauth2/jwks"))
                    .andRespond(withSuccess(new JWKSet(KEY.toPublicJWK()).toString(), MediaType.APPLICATION_JSON));
            server.expect(manyTimes(), requestTo("https://identity.example.test/oauth2/introspect"))
                    .andRespond(request -> {
                        if (status.unavailable.get()) return withStatus(HttpStatus.SERVICE_UNAVAILABLE).createResponse(request);
                        if (!status.active.get()) return withSuccess("{\"active\":false}", MediaType.APPLICATION_JSON).createResponse(request);
                        String form = ((MockClientHttpRequest) request).getBodyAsString();
                        String encoded = java.util.Arrays.stream(form.split("&")).filter(part -> part.startsWith("token="))
                                .findFirst().orElseThrow().substring("token=".length());
                        try {
                            String subject = SignedJWT.parse(java.net.URLDecoder.decode(encoded, StandardCharsets.UTF_8)).getJWTClaimsSet().getSubject();
                            if (!java.util.Set.of("employee", "peer", "identity-service").contains(subject)) throw new IllegalStateException("Unexpected fixture subject");
                            return withSuccess("{\"active\":true,\"sub\":\"" + subject + "\"}", MediaType.APPLICATION_JSON).createResponse(request);
                        } catch (java.text.ParseException ex) { throw new java.io.IOException("Invalid fixture token", ex); }
                    });
            var transport = mock(TrustedOidcTransport.class);
            when(transport.restTemplate()).thenReturn(rest);
            return transport;
        }
    }
}
