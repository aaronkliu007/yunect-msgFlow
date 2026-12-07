package com.yunect.msgflow.workflow.api;

/** One or more selected messages are not visible to the current member. */
public final class SelectionUnavailableException extends IllegalStateException {
    public SelectionUnavailableException() { super("Selected messages are unavailable"); }
}
