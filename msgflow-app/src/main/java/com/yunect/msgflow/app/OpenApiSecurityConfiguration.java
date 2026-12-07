package com.yunect.msgflow.app;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;
import org.yunect.foundation.security.Pbkdf2PasswordHasher;

@Configuration(proxyBeanMethods=false)
@EnableWebSecurity
@ConditionalOnProperty(prefix="msgflow.openapi",name="enabled",havingValue="true")
class OpenApiSecurityConfiguration {
    @Bean @Order(1) SecurityFilterChain openApiSecurity(HttpSecurity http,@Value("${msgflow.openapi.key-hash}") String hash,
            @Value("${msgflow.openapi.client-id}") String client,@Value("${msgflow.openapi.tenant-id}") String tenant) throws Exception {
        if(hash==null||!hash.startsWith("pbkdf2-sha256$")||!valid(client,128)||!valid(tenant,128))throw new IllegalArgumentException("Invalid Open API configuration");
        http.securityMatcher("/open-api/**").authorizeHttpRequests(auth->auth.anyRequest().authenticated())
            .csrf(csrf->csrf.disable()).sessionManagement(session->session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(cache->cache.disable()).exceptionHandling(errors->errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
            .addFilterBefore(new KeyFilter(hash,new OpenApiClient(client,tenant)),AnonymousAuthenticationFilter.class);
        return http.build();
    }
    private static boolean valid(String value,int max){return value!=null&&!value.isBlank()&&value.length()<=max&&value.chars().noneMatch(Character::isISOControl);}
    private static final class KeyFilter extends OncePerRequestFilter {
        private final String hash;private final OpenApiClient client;private final Pbkdf2PasswordHasher hasher=new Pbkdf2PasswordHasher();
        KeyFilter(String hash,OpenApiClient client){this.hash=hash;this.client=client;}
        @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)throws ServletException,IOException {
            var values=Collections.list(request.getHeaders("X-API-Key"));
            if(request.isSecure()&&values.size()==1&&values.get(0)!=null&&values.get(0).length()<=512){
                char[] key=values.get(0).toCharArray();
                try{if(hasher.verify(key,hash)){var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(client,null,java.util.List.of()));SecurityContextHolder.setContext(context);}}
                finally{Arrays.fill(key,'\0');}
            }
            chain.doFilter(request,response);
        }
    }
}
