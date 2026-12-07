package com.yunect.msgflow.workflow.api;

/** The target system did not authorize the current employee to create this item. */
public final class WorkItemCreationDeniedException extends RuntimeException {
    public WorkItemCreationDeniedException(){super("Work item creation not authorized");}
}
