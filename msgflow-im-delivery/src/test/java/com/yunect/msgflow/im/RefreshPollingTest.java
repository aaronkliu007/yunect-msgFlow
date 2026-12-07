package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.MessageRefreshQueue;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ScheduledFuture;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RefreshPollingTest {
    @Test void startsOnceProcessesBoundedBatchAndStopsWithoutInterrupting() {
        var queue=mock(MessageRefreshQueue.class);
        var claim=new MessageRefreshQueue.Claim("event", "lease");
        when(queue.claim()).thenReturn(Optional.of(claim));
        when(queue.recipients(claim)).thenReturn(Optional.of(java.util.List.of()));
        when(queue.complete(claim)).thenReturn(true);
        var scheduler=mock(TaskScheduler.class);
        var future=mock(ScheduledFuture.class);
        var task=org.mockito.ArgumentCaptor.forClass(Runnable.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(task.capture(),any(Instant.class),eq(Duration.ofMillis(200)));
        var polling=new RefreshPolling(new RefreshDispatcher(queue, recipient -> {}),scheduler,Duration.ofMillis(200),3);
        polling.start();polling.start();
        verify(scheduler,times(1)).scheduleWithFixedDelay(any(Runnable.class),any(Instant.class),eq(Duration.ofMillis(200)));
        task.getValue().run();verify(queue,times(3)).claim();
        polling.stop();assertFalse(polling.isRunning());verify(future).cancel(false);
        task.getValue().run();verify(queue,times(3)).claim();
    }
    @Test void unavailableQueueStopsTheCurrentBatchAndCanRecoverNextTick() {
        var queue=mock(MessageRefreshQueue.class);
        when(queue.claim()).thenThrow(new IllegalStateException()).thenReturn(Optional.empty());
        var scheduler=mock(TaskScheduler.class);var future=mock(ScheduledFuture.class);
        var task=org.mockito.ArgumentCaptor.forClass(Runnable.class);
        doReturn(future).when(scheduler).scheduleWithFixedDelay(task.capture(),any(Instant.class),any(Duration.class));
        var polling=new RefreshPolling(new RefreshDispatcher(queue, recipient -> {}),scheduler,Duration.ofSeconds(1),10);
        polling.start();task.getValue().run();verify(queue,times(1)).claim();
        task.getValue().run();verify(queue,times(2)).claim();polling.stop();
    }
    @Test void rejectsUnboundedOrAggressiveSettings() {
        var dispatcher=new RefreshDispatcher(mock(MessageRefreshQueue.class), recipient -> {});var scheduler=mock(TaskScheduler.class);
        assertThrows(IllegalArgumentException.class,()->new RefreshPolling(dispatcher,scheduler,Duration.ofMillis(99),1));
        assertThrows(IllegalArgumentException.class,()->new RefreshPolling(dispatcher,scheduler,Duration.ofSeconds(61),1));
        assertThrows(IllegalArgumentException.class,()->new RefreshPolling(dispatcher,scheduler,Duration.ofSeconds(1),0));
        assertThrows(IllegalArgumentException.class,()->new RefreshPolling(dispatcher,scheduler,Duration.ofSeconds(1),101));
    }
}
