package com.yunect.msgflow.im;

import com.yunect.msgflow.core.api.ChatIdentity;

/** 仅发送不含消息正文及业务数据的刷新提示；具体供应商实现可替换。 */
public interface RefreshSignalTransport {
    void signal(ChatIdentity recipient);
}
