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
/**
 * Legacy OIDC (JWT) fixtures shared by the opt-in HTTP tests (enabled via -Dmsgflow.*-http-test=true).
 *
 * <p>The former IdentityHttpTest scenario was removed: msgFlow now runs on its own accounts and the
 * OIDC resource-server mode conflicts with the local security chain. Keep these helpers only while the
 * dependent opt-in tests still exist.
 */
final class OidcTestSupport {
    private static final RSAKey KEY = makeKey();

    private OidcTestSupport() {}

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
