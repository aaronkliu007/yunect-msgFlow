package com.yunect.msgflow.app;

import java.io.Serializable;
import java.time.Instant;

/** 服务端会话中的产品账号，不是对外令牌。 */
record LocalPrincipal(String tenant,String subject,long credentialVersion,Instant expiresAt,String sessionId) implements Serializable { }
