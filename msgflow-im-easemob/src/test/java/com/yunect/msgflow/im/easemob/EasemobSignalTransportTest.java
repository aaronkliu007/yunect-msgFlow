package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.net.URI;
import java.time.*;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.http.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class EasemobSignalTransportTest {
    private final ChatIdentity alice=new ChatIdentity("https://identity.test","tenant","alice");
    @Test void sendsOnlyFixedCommandAndCachesTheServerAppToken(){
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var trusted=mock(TrustedOidcTransport.class);when(trusted.restTemplate()).thenReturn(http);
        server.expect(requestTo("https://im.example.test/org/app/token")).andExpect(method(HttpMethod.POST))
            .andExpect(content().json("{\"grant_type\":\"client_credentials\",\"client_id\":\"id\",\"client_secret\":\"secret\",\"ttl\":3600}"))
            .andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        for(int i=0;i<2;i++)server.expect(requestTo("https://im.example.test/org/app/messages/users")).andExpect(method(HttpMethod.POST)).andExpect(header("Authorization","Bearer app-token"))
            .andExpect(content().json("{\"from\":\"system\",\"to\":[\"mapped\"],\"type\":\"cmd\",\"body\":{\"action\":\"msgflow.refresh.v1\"},\"ext\":{\"em_ignore_notification\":true}}",true))
            .andRespond(withSuccess("{\"data\":{\"mapped\":\"message-1\"}}",MediaType.APPLICATION_JSON));
        var tokens=new EasemobAppToken(URI.create("https://im.example.test"),"org","app","id","secret",trusted,Clock.systemUTC());
        var transport=new EasemobSignalTransport(URI.create("https://im.example.test"),"org","app","system",trusted,tokens,actor->Optional.of("mapped"));
        transport.signal(alice);transport.signal(alice);server.verify();
    }
    @Test void rejectsUnmappedUsersAndUnconfirmedResponsesWithoutLeakingProviderDetails(){
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var trusted=mock(TrustedOidcTransport.class);when(trusted.restTemplate()).thenReturn(http);
        var tokens=new EasemobAppToken(URI.create("https://im.example.test"),"org","app","id","secret",trusted,Clock.systemUTC());
        var missing=new EasemobSignalTransport(URI.create("https://im.example.test"),"org","app","system",trusted,tokens,actor->Optional.empty());
        assertThrows(IllegalStateException.class,()->missing.signal(alice));
        var invalid=new EasemobSignalTransport(URI.create("https://im.example.test"),"org","app","system",trusted,tokens,actor->Optional.of("Bad/Identifier"));
        assertThrows(IllegalStateException.class,()->invalid.signal(alice));
        server.expect(requestTo("https://im.example.test/org/app/token")).andRespond(withSuccess("{\"access_token\":\"app-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://im.example.test/org/app/messages/users")).andRespond(withSuccess("{\"data\":{\"other\":\"1\"},\"secret\":\"not-for-logs\"}",MediaType.APPLICATION_JSON));
        var transport=new EasemobSignalTransport(URI.create("https://im.example.test"),"org","app","system",trusted,tokens,actor->Optional.of("mapped"));
        var failure=assertThrows(IllegalStateException.class,()->transport.signal(alice));assertFalse(failure.toString().contains("not-for-logs"));assertNull(failure.getCause());server.verify();
    }
    @Test void rejectsMismatchedTokenAndDeliveryOrigins(){
        var trusted=mock(TrustedOidcTransport.class);var tokens=new EasemobAppToken(URI.create("https://im.example.test"),"org","app","id","secret",trusted,Clock.systemUTC());
        assertThrows(IllegalArgumentException.class,()->new EasemobSignalTransport(URI.create("https://other.example.test"),"org","app","system",trusted,tokens,actor->Optional.of("mapped")));
        assertThrows(IllegalArgumentException.class,()->new EasemobSignalTransport(URI.create("https://im.example.test"),"org","other","system",trusted,tokens,actor->Optional.of("mapped")));
    }
    @Test void unauthorizedDeliveryInvalidatesTokenButDoesNotRepeatTheSend(){
        var http=new RestTemplate();var server=MockRestServiceServer.bindTo(http).build();var trusted=mock(TrustedOidcTransport.class);when(trusted.restTemplate()).thenReturn(http);
        var tokenUrl="https://im.example.test/org/app/token";var sendUrl="https://im.example.test/org/app/messages/users";
        server.expect(requestTo(tokenUrl)).andRespond(withSuccess("{\"access_token\":\"old-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo(sendUrl)).andExpect(header("Authorization","Bearer old-token")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        server.expect(requestTo(tokenUrl)).andRespond(withSuccess("{\"access_token\":\"new-token\",\"expires_in\":3600}",MediaType.APPLICATION_JSON));
        server.expect(requestTo(sendUrl)).andExpect(header("Authorization","Bearer new-token")).andRespond(withSuccess("{\"data\":{\"mapped\":\"1\"}}",MediaType.APPLICATION_JSON));
        var tokens=new EasemobAppToken(URI.create("https://im.example.test"),"org","app","id","secret",trusted,Clock.systemUTC());
        var transport=new EasemobSignalTransport(URI.create("https://im.example.test"),"org","app","system",trusted,tokens,actor->Optional.of("mapped"));
        assertThrows(IllegalStateException.class,()->transport.signal(alice));transport.signal(alice);server.verify();
    }
}
