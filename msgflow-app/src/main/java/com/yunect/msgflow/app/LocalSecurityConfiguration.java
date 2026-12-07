package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountSessionState;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods=false)
@EnableWebSecurity
@ConditionalOnWebApplication(type=ConditionalOnWebApplication.Type.SERVLET)
class LocalSecurityConfiguration {
    @Bean SecurityFilterChain localSecurity(HttpSecurity http, AccountSessionState accounts) throws Exception {
        var csrf=CookieCsrfTokenRepository.withHttpOnlyFalse(); csrf.setHeaderName("X-CSRF-TOKEN");
        http.authorizeHttpRequests(auth->auth.requestMatchers("/", "/index.html", "/login.html", "/assets/**", "/api/local-login", "/api/csrf", "/actuator/health").permitAll().anyRequest().authenticated())
            .csrf(config->config.csrfTokenRepository(csrf).csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler()))
            .exceptionHandling(config->config.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .requestCache(config->config.disable())
            .logout(config->config.logoutSuccessHandler((request,response,authentication)->response.setStatus(204)))
            .addFilterAfter(new AccountStateFilter(accounts),SecurityContextHolderFilter.class);
        return http.build();
    }
    private static final class AccountStateFilter extends OncePerRequestFilter {
        private final AccountSessionState accounts;
        AccountStateFilter(AccountSessionState accounts){this.accounts=accounts;}
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException,IOException {
            var auth=SecurityContextHolder.getContext().getAuthentication();
            if(auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LocalPrincipal principal) {
                try {
                    boolean valid=principal.expiresAt().isAfter(java.time.Instant.now())
                        && accounts.find(principal.tenant(),principal.subject()).filter(s->s.enabled() && s.credentialVersion()==principal.credentialVersion()).isPresent();
                    if(!valid){var session=request.getSession(false);if(session!=null)session.invalidate();SecurityContextHolder.clearContext();}
                    else {
                        var now=java.time.Instant.now();
                        var jwt=new org.springframework.security.oauth2.jwt.Jwt(principal.sessionId(),now,principal.expiresAt(),java.util.Map.of("alg","none"),java.util.Map.of("iss","https://msgflow.local","sub",principal.subject(),"aud",java.util.List.of("msgflow"),"client_id","msgflow-local","tenant_id",principal.tenant(),"sid",principal.sessionId()));
                        var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(new JwtAuthenticationToken(jwt,java.util.List.of()));SecurityContextHolder.setContext(context);
                    }
                } catch(RuntimeException failure){SecurityContextHolder.clearContext();response.sendError(503);return;}
            }
            chain.doFilter(request,response);
        }
    }
}
