package com.yunect.msgflow.im;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.ScheduledFuture;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.TaskScheduler;

/** 调度产品内的提醒领取；真正的领取、授权和重试由核心队列负责。 */
final class RefreshPolling implements SmartLifecycle {
    private final RefreshDispatcher dispatcher;
    private final TaskScheduler scheduler;
    private final Duration delay;
    private final int batchSize;
    private volatile boolean running;
    private ScheduledFuture<?> future;

    RefreshPolling(RefreshDispatcher dispatcher, TaskScheduler scheduler, Duration delay, int batchSize) {
        this.dispatcher=Objects.requireNonNull(dispatcher);this.scheduler=Objects.requireNonNull(scheduler);
        if(delay==null||delay.compareTo(Duration.ofMillis(100))<0||delay.compareTo(Duration.ofSeconds(60))>0||batchSize<1||batchSize>100)
            throw new IllegalArgumentException("Invalid refresh polling settings");
        this.delay=delay;this.batchSize=batchSize;
    }
    @Override public synchronized void start() {
        if(running)return;
        running=true;
        try {
            future=Objects.requireNonNull(scheduler.scheduleWithFixedDelay(this::poll,Instant.now().plus(delay),delay));
        } catch(RuntimeException failure) {running=false;throw failure;}
    }
    private void poll() {
        try {
            for(int i=0;i<batchSize&&running;i++) {
                var result=dispatcher.deliverOne();
                if(result!=RefreshDispatcher.Result.DELIVERED)break;
            }
        } catch(RuntimeException failure) {
            System.getLogger(RefreshPolling.class.getName()).log(System.Logger.Level.WARNING,"Refresh polling failed; will retry on next cycle");
        }
    }
    @Override public synchronized void stop() {
        running=false;
        if(future!=null){future.cancel(false);future=null;}
    }
    @Override public boolean isRunning(){return running;}
}
