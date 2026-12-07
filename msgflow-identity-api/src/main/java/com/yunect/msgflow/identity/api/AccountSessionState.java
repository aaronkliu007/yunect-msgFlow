package com.yunect.msgflow.identity.api;

import java.util.Optional;

/** 产品账号状态，供经授权的会话状态检查使用；不可据此授予业务权限。 */
public interface AccountSessionState {
    Optional<State> find(String tenantId, String subjectId);
    record State(boolean enabled, long credentialVersion) {
        public State {
            if (credentialVersion < 0) throw new IllegalArgumentException("Invalid account version");
        }
    }
}
