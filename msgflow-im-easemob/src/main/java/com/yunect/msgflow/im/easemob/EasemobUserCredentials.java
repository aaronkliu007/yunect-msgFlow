package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.im.api.ImUserCredentials;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** 仅供已鉴权的应用服务调用；不接受客户端指定的环信账号。 */
final class EasemobUserCredentials implements ImUserCredentials {
    private final EasemobEndpoint endpoint;
    private final String appKey;
    private final TrustedOidcTransport network;
    private final EasemobAppToken appToken;
    private final JdbcEasemobAccountMapping mapping;
    private final Clock clock;
    private final Object[] locks=new Object[64];
    EasemobUserCredentials(URI origin,String org,String app,TrustedOidcTransport network,EasemobAppToken appToken,JdbcEasemobAccountMapping mapping,Clock clock){
        endpoint=new EasemobEndpoint(origin,org,app);appKey=org+"#"+app;this.network=Objects.requireNonNull(network);
        this.appToken=Objects.requireNonNull(appToken);this.mapping=Objects.requireNonNull(mapping);this.clock=Objects.requireNonNull(clock);
        if(!appToken.forEndpoint(endpoint)||!mapping.forEndpoint(endpoint))throw new IllegalArgumentException("Mismatched IM endpoint");
        java.util.Arrays.setAll(locks,index->new Object());
    }
    @Override public Credential issue(ChatIdentity actor) {
        Objects.requireNonNull(actor);
        synchronized(locks[(actor.hashCode()&Integer.MAX_VALUE)%locks.length]) {
            String manager=null;
            try {
                String username=mapping.reserve(actor);
                var existing=mapping.find(actor);
                if(existing.isPresent()&&!existing.get().equals(username))throw new IllegalStateException();
                Instant start=clock.instant();manager=appToken.get();
                var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.setAccept(List.of(MediaType.APPLICATION_JSON));headers.setBearerAuth(manager);
                var request=Map.of("grant_type","inherit","username",username,"autoCreateUser",existing.isEmpty(),"ttl",600);
                var response=network.restTemplate().exchange(endpoint.uri("token"),HttpMethod.POST,new HttpEntity<>(request,headers),Map.class);
                var body=response.getBody();Object raw=body==null?null:body.get("access_token"),ttl=body==null?null:body.get("expires_in"),person=body==null?null:body.get("user");
                if(response.getStatusCode().value()!=200||!(raw instanceof String token)||!EasemobEndpoint.token(token)||
                    !(ttl instanceof Integer||ttl instanceof Long)||((Number)ttl).longValue()<61||((Number)ttl).longValue()>600||
                    !(person instanceof Map<?,?> user)||!username.equals(user.get("username"))||!Boolean.TRUE.equals(user.get("activated")))throw new IllegalStateException();
                Instant expiry=start.plusSeconds(((Number)ttl).longValue());
                if(!clock.instant().plusSeconds(30).isBefore(expiry))throw new IllegalStateException();
                mapping.confirmRegistered(actor,username);
                if(!mapping.find(actor).filter(username::equals).isPresent())throw new IllegalStateException();
                return new Credential(appKey,username,token,expiry);
            } catch(HttpClientErrorException failure) {
                if(failure.getStatusCode().value()==401&&manager!=null)appToken.invalidate(manager);
                throw new IllegalStateException("IM user credential unavailable");
            } catch(RuntimeException failure) {throw new IllegalStateException("IM user credential unavailable");}
        }
    }
}
