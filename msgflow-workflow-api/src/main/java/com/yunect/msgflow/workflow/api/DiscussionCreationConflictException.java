package com.yunect.msgflow.workflow.api;

/** The same request ID was already reserved for different input. */
public final class DiscussionCreationConflictException extends IllegalStateException {
    public DiscussionCreationConflictException(){super("Conflicting creation request");}
}
