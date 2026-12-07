package com.yunect.msgflow.core.api;

public final class DirectoryConflictException extends IllegalStateException {
    public DirectoryConflictException(){super("Directory record changed");}
}
