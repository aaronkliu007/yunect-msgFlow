package com.yunect.msgflow.workflow.api;

/** The work item is already linked to different source messages. */
public final class DiscussionLinkConflictException extends IllegalStateException {
    public DiscussionLinkConflictException() { super("Work item source conflict"); }
}
