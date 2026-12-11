package com.yunect.msgflow.core.api;

import java.util.List;
import java.util.Optional;

/** 仅供受信任的产品内部投递模块调用，不授予消息内容访问权限。 */
public interface MessageRefreshQueue {
    int MAX_RECIPIENTS=50;
    record Claim(String eventId,String leaseToken) { }
    Optional<Claim> claim();
    /** 租约失效时返回空；有效但没有可接收成员时返回空列表。 */
    Optional<List<ChatIdentity>> recipients(Claim claim);
    boolean complete(Claim claim);
    boolean retry(Claim claim);
}
