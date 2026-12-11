package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageRefreshQueue;
import java.util.*;

/** 仅通过核心公开契约领取提醒，重复提示不授予消息访问权限。 */
public final class RefreshDispatcher {
    public enum Result { IDLE,DELIVERED,RETRY_SCHEDULED,LEASE_LOST,UNAVAILABLE }
    private final MessageRefreshQueue queue;private final RefreshSignalTransport transport;
    public RefreshDispatcher(MessageRefreshQueue queue,RefreshSignalTransport transport){this.queue=Objects.requireNonNull(queue);this.transport=Objects.requireNonNull(transport);}
    public Result deliverOne(){
        final Optional<MessageRefreshQueue.Claim> acquired;
        try{acquired=queue.claim();}catch(RuntimeException failure){return Result.UNAVAILABLE;}
        if(acquired==null)return Result.UNAVAILABLE;if(acquired.isEmpty())return Result.IDLE;var claim=acquired.get();
        try {
            var initial=queue.recipients(claim);if(initial==null)throw new IllegalStateException("Invalid recipients");if(initial.isEmpty())return Result.LEASE_LOST;
            var recipients=checked(initial.get(),null);
            for(var recipient:recipients){
                var current=queue.recipients(claim);if(current==null)throw new IllegalStateException("Invalid recipients");if(current.isEmpty())return Result.LEASE_LOST;
                if(checked(current.get(),recipients).contains(recipient))transport.signal(recipient);
            }
            return queue.complete(claim)?Result.DELIVERED:Result.LEASE_LOST;
        } catch(RuntimeException failure){
            try{return queue.retry(claim)?Result.RETRY_SCHEDULED:Result.LEASE_LOST;}catch(RuntimeException unavailable){return Result.UNAVAILABLE;}
        }
    }
    private static List<ChatIdentity> checked(List<ChatIdentity> values,List<ChatIdentity> original){
        if(values==null||values.size()>MessageRefreshQueue.MAX_RECIPIENTS||values.stream().anyMatch(Objects::isNull)||new HashSet<>(values).size()!=values.size())throw new IllegalStateException("Invalid recipients");
        ChatIdentity scope=original!=null&&!original.isEmpty()?original.getFirst():values.isEmpty()?null:values.getFirst();
        if(scope!=null&&values.stream().anyMatch(value->!scope.issuer().equals(value.issuer())||!scope.tenantId().equals(value.tenantId())))throw new IllegalStateException("Invalid recipients");
        return List.copyOf(values);
    }
}
