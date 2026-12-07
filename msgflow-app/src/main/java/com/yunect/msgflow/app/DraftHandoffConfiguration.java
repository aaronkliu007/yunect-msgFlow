package com.yunect.msgflow.app;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.modules.workflow.handoff",name="enabled",havingValue="true")
class DraftHandoffConfiguration {
    @Bean DraftHandoffLink draftHandoffLink(Environment env){return new DraftHandoffLink(env.getRequiredProperty("msgflow.devflow.web-origin"));}
}
