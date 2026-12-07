package com.yunect.msgflow.app;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 从当前浏览器服务端会话获取 DevFlow 授权客户端；返回前按 DevFlow 受众验证并绑定当前员工会话。 */
final class ServerSessionDevFlowCredentials implements DevFlowSessionCredentials {
    private final OAuth2AuthorizedClientManager clients;
    private final JwtDecoder devflowDecoder;
    ServerSessionDevFlowCredentials(OAuth2AuthorizedClientManager clients,JwtDecoder devflowDecoder){this.clients=Objects.requireNonNull(clients);this.devflowDecoder=Objects.requireNonNull(devflowDecoder);}
    @Override public String currentToken(){
        if(!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes))return null;
        HttpServletRequest request=attributes.getRequest();HttpServletResponse response=attributes.getResponse();
        if(response==null||request.getHeader("Authorization")!=null)return null;
        var session=request.getSession(false);if(session==null)return null;
        Object stored=session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        if(!(stored instanceof SecurityContext context)||!(context.getAuthentication() instanceof OAuth2AuthenticationToken login)
            ||!login.isAuthenticated()||!"msgflow".equals(login.getAuthorizedClientRegistrationId())||!(login.getPrincipal() instanceof OidcUser))return null;
        if(!(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken current)||!current.isAuthenticated())return null;
        var authorize=OAuth2AuthorizeRequest.withClientRegistrationId("devflow").principal(login)
            .attributes(values->{values.put(HttpServletRequest.class.getName(),request);values.put(HttpServletResponse.class.getName(),response);}).build();
        var client=clients.authorize(authorize);
        if(client==null||client.getAccessToken()==null||!"devflow".equals(client.getClientRegistration().getRegistrationId())
            ||!Objects.equals(login.getName(),client.getPrincipalName()))return null;
        try {
            var msgflow=current.getToken();var devflow=devflowDecoder.decode(client.getAccessToken().getTokenValue());
            Object sid=msgflow.getClaims().get("sid"),otherSid=devflow.getClaims().get("sid");
            Object tenant=msgflow.getClaims().get("tenant_id"),otherTenant=devflow.getClaims().get("tenant_id");
            var user=(OidcUser)login.getPrincipal();
            if(msgflow.getIssuer()==null||devflow.getIssuer()==null||user.getIdToken().getIssuer()==null
                ||!msgflow.getIssuer().toExternalForm().equals(devflow.getIssuer().toExternalForm())||!msgflow.getIssuer().toExternalForm().equals(user.getIdToken().getIssuer().toExternalForm())
                ||msgflow.getSubject()==null||msgflow.getSubject().isBlank()||!msgflow.getSubject().equals(devflow.getSubject())
                ||!msgflow.getSubject().equals(user.getSubject())||!msgflow.getSubject().equals(user.getIdToken().getSubject())
                ||!(tenant instanceof String t)||t.isBlank()||!t.equals(otherTenant)||!t.equals(user.getIdToken().getClaimAsString("tenant_id"))
                ||!(sid instanceof String s)||s.isBlank()||s.length()>256||s.chars().anyMatch(Character::isISOControl)||!s.equals(otherSid)
                ||!Objects.equals(devflow.getClaimAsString("client_id"),client.getClientRegistration().getClientId()))return null;
            return client.getAccessToken().getTokenValue();
        } catch(BadJwtException invalid) {return null;}
        catch(IllegalArgumentException|NullPointerException invalid) {return null;}
    }
}
