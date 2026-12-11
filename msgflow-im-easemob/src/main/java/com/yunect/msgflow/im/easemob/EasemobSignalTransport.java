package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.im.RefreshSignalTransport;
import java.net.URI;
import java.util.*;
import java.util.function.Function;
import org.springframework.http.*;
import org.springframework.web.client.HttpClientErrorException;
import org.yunect.foundation.oidc.TrustedOidcTransport;

/** 环信只接收固定刷新命令，不接收聊天正文或业务数据。 */
public final class EasemobSignalTransport implements RefreshSignalTransport {
    private final EasemobEndpoint endpoint;private final String systemUser;private final TrustedOidcTransport transport;private final EasemobAppToken tokens;
    private final Function<ChatIdentity,Optional<String>> mapping;
    public EasemobSignalTransport(URI origin,String org,String app,String systemUser,TrustedOidcTransport transport,EasemobAppToken tokens,Function<ChatIdentity,Optional<String>> mapping){
        this.endpoint=new EasemobEndpoint(origin,org,app);if(!EasemobEndpoint.user(systemUser))throw new IllegalArgumentException("Invalid IM sender");
        this.systemUser=systemUser;this.transport=Objects.requireNonNull(transport);this.tokens=Objects.requireNonNull(tokens);if(!tokens.forEndpoint(endpoint))throw new IllegalArgumentException("Mismatched IM endpoint");this.mapping=Objects.requireNonNull(mapping);
    }
    @Override public void signal(ChatIdentity recipient){
        Objects.requireNonNull(recipient);String token=null;
        try {
            var result=mapping.apply(recipient);if(result==null)throw new IllegalStateException();
            if(result.isEmpty())return; // 没有已确认的供应商账号时，客户端仍可使用定时同步。
            var target=result.orElseThrow();
            if(!EasemobEndpoint.user(target)||target.equals(systemUser))throw new IllegalStateException();
            token=tokens.get();var headers=new HttpHeaders();headers.setContentType(MediaType.APPLICATION_JSON);headers.setAccept(List.of(MediaType.APPLICATION_JSON));headers.setBearerAuth(token);
            var body=Map.of("from",systemUser,"to",List.of(target),"type","cmd","body",Map.of("action","msgflow.refresh.v1"),"ext",Map.of("em_ignore_notification",true));
            var response=transport.restTemplate().exchange(endpoint.uri("messages","users"),HttpMethod.POST,new HttpEntity<>(body,headers),Map.class);
            var data=response.getBody();Object entries=data==null?null:data.get("data");
            if(response.getStatusCode().value()!=200||!(entries instanceof Map<?,?> map)||map.size()!=1||!(map.get(target) instanceof String id)||id.isBlank()||id.length()>128||id.chars().anyMatch(Character::isISOControl))throw new IllegalStateException();
        }catch(HttpClientErrorException failure){if(failure.getStatusCode().value()==401&&token!=null)tokens.invalidate(token);throw new IllegalStateException("IM delivery unavailable");}
        catch(RuntimeException failure){throw new IllegalStateException("IM delivery unavailable");}
    }
}
