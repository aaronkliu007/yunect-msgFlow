package com.yunect.msgflow.workflow;

import com.yunect.msgflow.core.api.ChatIdentity;
import com.yunect.msgflow.core.api.MessageSelectionAccess;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DiscussionDraftServiceTest {
    @Test void createsEditableDraftFromOnlySelectedAuthorizedMessagesAndPreservesSource() {
        MessageSelectionAccess messages = (subject, conversation, ids) -> {
            assertEquals(identity("employee"), subject); assertEquals("room", conversation);
            assertEquals(List.of("m1", "m2"), ids);
            return Optional.of(List.of("first", "second"));
        };
        var draft = new DiscussionDraftService(messages).prepare(identity("employee"), "room", List.of("m1", "m2"));
        assertEquals("room", draft.conversationId());
        assertEquals(List.of("m1", "m2"), draft.sources().stream().map(source -> source.messageId()).toList());
        assertEquals("first\n\nsecond", draft.editableText());
        assertThrows(UnsupportedOperationException.class, () -> draft.sources().clear());
    }
    @Test void doesNotReturnPartialDraftIfAnySourceIsUnavailableOrRevoked() {
        var denied = new DiscussionDraftService((subject, conversation, ids) -> Optional.empty());
        var error = assertThrows(IllegalStateException.class, () -> denied.prepare(identity("employee"), "room", List.of("m1", "m2")));
        assertFalse(error.getMessage().contains("m1"));
        var failure = new DiscussionDraftService((subject, conversation, id) -> { throw new IllegalStateException("backend unavailable"); });
        assertThrows(IllegalStateException.class, () -> failure.prepare(identity("employee"), "room", List.of("m1")));
    }
    @Test void rejectsDuplicatesEmptyAndExcessiveSelectionsBeforeAccessingSources() {
        var service = new DiscussionDraftService((subject, conversation, id) -> { fail("invalid selection must not read"); return Optional.empty(); });
        assertThrows(IllegalArgumentException.class, () -> service.prepare(identity("employee"), "room", List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(identity("employee"), "room", List.of("m1", "m1")));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(identity("employee"), "room", java.util.stream.IntStream.range(0, 21).mapToObj(Integer::toString).toList()));
        assertThrows(IllegalArgumentException.class, () -> service.prepare(identity(" "), "room", List.of("m1")));
    }
    @Test void refusesUnboundedSourceText() {
        var service = new DiscussionDraftService((subject, conversation, id) -> Optional.of(List.of("x".repeat(16385))));
        assertThrows(IllegalStateException.class, () -> service.prepare(identity("employee"), "room", List.of("m1")));
    }
    @Test void longSelectionsPreserveAllSourcesAndExplainTheBoundedDraft() {
        var ids=java.util.stream.IntStream.range(0,17).mapToObj(i->"m"+i).toList();
        var previews=new java.util.ArrayList<String>();for(int i=0;i<16;i++)previews.add("a".repeat(1000));
        previews.add("b".repeat(351)+"😀"+"c".repeat(647));
        var draft=new DiscussionDraftService((actor,room,selected)->Optional.of(previews)).prepare(identity("employee"),"room",ids);
        assertTrue(draft.truncated());assertEquals(ids,draft.sources().stream().map(source->source.messageId()).toList());
        assertEquals(previews,draft.sources().stream().map(source->source.preview()).toList());
        assertTrue(draft.editableText().length()<=16384);assertFalse(Character.isHighSurrogate(draft.editableText().charAt(draft.editableText().length()-1)));
        previews.set(16,"b".repeat(352));
        var exact=new DiscussionDraftService((actor,room,selected)->Optional.of(previews)).prepare(identity("employee"),"room",ids);
        assertFalse(exact.truncated());assertEquals(16384,exact.editableText().length());
    }
    private static ChatIdentity identity(String subject) { return new ChatIdentity("https://identity.example.test", "tenant-a", subject); }
}
