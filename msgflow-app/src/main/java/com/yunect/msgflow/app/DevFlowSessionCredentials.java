package com.yunect.msgflow.app;

/** Supplies only the DevFlow access token bound to the current server-side authenticated session. */
@FunctionalInterface
public interface DevFlowSessionCredentials {
    String currentToken();
}
