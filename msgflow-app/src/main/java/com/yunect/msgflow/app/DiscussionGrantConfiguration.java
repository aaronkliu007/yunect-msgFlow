package com.yunect.msgflow.app;

import com.yunect.msgflow.identity.api.AccountSessionState;
import com.yunect.msgflow.workflow.api.DiscussionGrantOwnerStatus;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 通过账号公开契约确认授权发起人仍可用。 */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.modules.workflow.open-grants",name="enabled",havingValue="true")
class DiscussionGrantConfiguration {
    @Bean DiscussionGrantOwnerStatus discussionGrantOwnerStatus(AccountSessionState accounts) {
        return actor->"https://msgflow.local".equals(actor.issuer())&&accounts.find(actor.tenantId(),actor.subjectId()).filter(AccountSessionState.State::enabled).isPresent();
    }
}
