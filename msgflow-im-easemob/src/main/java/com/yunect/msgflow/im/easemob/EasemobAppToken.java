package com.yunect.msgflow.im.easemob;

import java.net.URI;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** 管理令牌只在服务端持有；传输策略复用已发布 Foundation 能力。 */
public final class EasemobAppToken {
    private final EasemobEndpoint endpoint;private final String clientId,clientSecret;private final TrustedOidcTransport transport;private final Clock clock;
    private String cached;private Instant refreshAt=Instant.EPOCH;
    public EasemobAppToken(URI origin,String org,String app,String clientId,String clientSecret,TrustedOidcTransport transport,Clock clock){
        this.endpoint=new EasemobEndpoint(origin,org,app);this.clientId=required(clientId);this.clientSecret=required(clientSecret);this.transport=Objects.requireNonNull(transport);this.clock=Objects.requireNonNull(clock);
    }
    public synchronized String get(){
        var now=clock.instant();if(cached!=null&&now.isBefore(refreshAt))return cached;
        try {
            var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.setAccept(List.of(MediaType.APPLICATION_JSON));
            var body=Map.of("grant_type","client_credentials","client_id",clientId,"client_secret",clientSecret,"ttl",3600);
            var response=transport.restTemplate().exchange(endpoint.uri("token"),HttpMethod.POST,new HttpEntity<>(body,headers),Map.class);
            var data=response.getBody();Object raw=data==null?null:data.get("access_token"),expires=data==null?null:data.get("expires_in");
            if(response.getStatusCode().value()!=200||!(raw instanceof String token)||!EasemobEndpoint.token(token)||!(expires instanceof Number seconds)||seconds.longValue()<61||seconds.longValue()>3600)throw new IllegalStateException();
            var until=now.plusSeconds(seconds.longValue()-60);if(!clock.instant().isBefore(until))throw new IllegalStateException();
            cached=token;refreshAt=until;return token;
        }catch(RuntimeException failure){cached=null;refreshAt=Instant.EPOCH;throw new IllegalStateException("IM authentication unavailable");}
    }
    synchronized void invalidate(String value){if(Objects.equals(cached,value)){cached=null;refreshAt=Instant.EPOCH;}}
    boolean forEndpoint(EasemobEndpoint candidate){return endpoint.uri("token").equals(candidate.uri("token"));}
    private static String required(String value){if(value==null||value.isBlank()||value.length()>512||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Invalid IM credential");return value;}
}
