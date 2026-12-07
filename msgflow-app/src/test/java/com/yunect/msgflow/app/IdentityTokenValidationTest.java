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
import java.time.Instant;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.OidcResourceServerConfiguration;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.ExpectedCount.manyTimes;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class IdentityTokenValidationTest {
    @Test void foundationValidatesIdentityAccessTokenAndRejectsWrongIssuerAudienceTypeAndKey() throws Exception {
        var key = new RSAKeyGenerator(2048).keyID("test-key").generate();
        var other = new RSAKeyGenerator(2048).keyID("other-key").generate();
        var rest = new RestTemplate();
        var server = MockRestServiceServer.bindTo(rest).build();
        server.expect(manyTimes(), requestTo("https://identity.example.test/oauth2/jwks"))
                .andRespond(withSuccess(new JWKSet(key.toPublicJWK()).toString(), MediaType.APPLICATION_JSON));
        var decoder = OidcResourceServerConfiguration.decoder(URI.create("https://identity.example.test"), "msgflow-api", URI.create("https://identity.example.test/oauth2/jwks"), rest);
        assertEquals("employee", decoder.decode(token(key, "https://identity.example.test", "msgflow-api", "at+jwt")).getSubject());
        assertThrows(JwtException.class, () -> decoder.decode(token(key, "https://evil.example.test", "msgflow-api", "at+jwt")));
        assertThrows(JwtException.class, () -> decoder.decode(token(key, "https://identity.example.test", "other-api", "at+jwt")));
        assertThrows(JwtException.class, () -> decoder.decode(token(key, "https://identity.example.test", "msgflow-api", "JWT")));
        assertThrows(JwtException.class, () -> decoder.decode(token(other, "https://identity.example.test", "msgflow-api", "at+jwt")));
    }
    private static String token(RSAKey key, String issuer, String audience, String type) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder().issuer(issuer).subject("employee").audience(audience).claim("client_id", "desktop")
                .claim("tenant_id", "tenant").claim("sid", "session").jwtID("test-id").issueTime(Date.from(now.minusSeconds(2))).expirationTime(Date.from(now.plusSeconds(120))).build();
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).type(new JOSEObjectType(type)).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }
}
