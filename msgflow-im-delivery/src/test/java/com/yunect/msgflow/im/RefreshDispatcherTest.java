package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefreshDispatcherTest {
    private final MessageRefreshQueue queue=mock(MessageRefreshQueue.class);
    private final RefreshSignalTransport transport=mock(RefreshSignalTransport.class);
    private final MessageRefreshQueue.Claim claim=new MessageRefreshQueue.Claim(UUID.randomUUID().toString(),UUID.randomUUID().toString());
    private final ChatIdentity alice=new ChatIdentity("https://id.test","tenant","alice"),bob=new ChatIdentity("https://id.test","tenant","bob");
    @Test void sendsOnlyToStillEligiblePeopleAndConfirmsAfterDelivery(){
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice,bob)),Optional.of(List.of(alice,bob)),Optional.of(List.of(alice)));
        when(queue.complete(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.DELIVERED,new RefreshDispatcher(queue,transport).deliverOne());
        verify(transport).signal(alice);verify(transport,never()).signal(bob);verify(queue).complete(claim);
    }
    @Test void failureRetriesWithoutExposingMessageOrAssumingDelivery(){
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice)));
        doThrow(new IllegalStateException("sensitive remote failure")).when(transport).signal(alice);when(queue.retry(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.RETRY_SCHEDULED,new RefreshDispatcher(queue,transport).deliverOne());verify(queue,never()).complete(any());
    }
    @Test void expiredLeaseAndMalformedRecipientsNeverSend(){
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.empty());
        assertEquals(RefreshDispatcher.Result.LEASE_LOST,new RefreshDispatcher(queue,transport).deliverOne());verifyNoInteractions(transport);
        reset(queue);when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice,new ChatIdentity(alice.issuer(),"other","bob"))));when(queue.retry(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.RETRY_SCHEDULED,new RefreshDispatcher(queue,transport).deliverOne());verifyNoInteractions(transport);
    }
    @Test void deliversGroupRefreshOnlyToStillEligibleMembers(){
        var charlie=new ChatIdentity("https://id.test","tenant","charlie");
        when(queue.claim()).thenReturn(Optional.of(claim));
        when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice,bob,charlie)),Optional.of(List.of(alice,bob,charlie)),Optional.of(List.of(alice,charlie)),Optional.of(List.of(alice,charlie)));
        when(queue.complete(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.DELIVERED,new RefreshDispatcher(queue,transport).deliverOne());
        verify(transport).signal(alice);verify(transport,never()).signal(bob);verify(transport).signal(charlie);verify(queue).complete(claim);
    }
    @Test void acceptsFiftyMembersAndRejectsOversizedRecipientLists(){
        var members=java.util.stream.IntStream.range(0,50).mapToObj(i->new ChatIdentity("https://id.test","tenant","u"+i)).toList();
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(members));when(queue.complete(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.DELIVERED,new RefreshDispatcher(queue,transport).deliverOne());verify(transport,times(50)).signal(any());
        reset(queue,transport);var oversized=new ArrayList<>(members);oversized.add(new ChatIdentity("https://id.test","tenant","extra"));
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(oversized));when(queue.retry(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.RETRY_SCHEDULED,new RefreshDispatcher(queue,transport).deliverOne());verifyNoInteractions(transport);
    }
    @Test void idleAndUnavailableQueueAreDistinct(){
        when(queue.claim()).thenReturn(Optional.empty()).thenThrow(new IllegalStateException("database"));var dispatcher=new RefreshDispatcher(queue,transport);
        assertEquals(RefreshDispatcher.Result.IDLE,dispatcher.deliverOne());assertEquals(RefreshDispatcher.Result.UNAVAILABLE,dispatcher.deliverOne());verifyNoInteractions(transport);
    }
    @Test void partialFailureRetainsEventAndExpiredLeaseStopsFurtherDelivery(){
        when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice,bob)));
        doThrow(new IllegalStateException("lost response")).when(transport).signal(bob);when(queue.retry(claim)).thenReturn(true);
        assertEquals(RefreshDispatcher.Result.RETRY_SCHEDULED,new RefreshDispatcher(queue,transport).deliverOne());verify(transport).signal(alice);verify(queue,never()).complete(any());
        reset(queue,transport);when(queue.claim()).thenReturn(Optional.of(claim));when(queue.recipients(claim)).thenReturn(Optional.of(List.of(alice,bob)),Optional.of(List.of(alice,bob)),Optional.empty());
        assertEquals(RefreshDispatcher.Result.LEASE_LOST,new RefreshDispatcher(queue,transport).deliverOne());verify(transport).signal(alice);verify(transport,never()).signal(bob);verify(queue,never()).complete(any());
    }
}
