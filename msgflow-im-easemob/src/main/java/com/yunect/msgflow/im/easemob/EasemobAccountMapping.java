package com.yunect.msgflow.im.easemob;

import com.yunect.msgflow.core.api.ChatIdentity;
import java.util.Optional;

/** 产品负责维护与校验账号映射；不能把身份服务标识直接当作环信账号。 */
public interface EasemobAccountMapping {
    Optional<String> find(ChatIdentity identity);
}
