package com.yunect.msgflow.im.api;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.time.Instant;

/** 应用调用前必须自行验证登录身份；客户端不能选择目标员工。 */
public interface ImUserCredentials {
    Credential issue(ChatIdentity actor);
    record Credential(String appKey,String userId,String token,Instant expiresAt) {
        @Override public String toString(){return "Credential[redacted]";}
    }
}
