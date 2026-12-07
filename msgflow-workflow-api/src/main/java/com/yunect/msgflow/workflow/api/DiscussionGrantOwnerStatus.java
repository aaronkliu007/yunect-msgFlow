package com.yunect.msgflow.workflow.api;

import com.yunect.msgflow.core.api.ChatIdentity;

/** 通过产品公开契约判断授权发起人当前是否可用。 */
@FunctionalInterface public interface DiscussionGrantOwnerStatus { boolean active(ChatIdentity actor); }
