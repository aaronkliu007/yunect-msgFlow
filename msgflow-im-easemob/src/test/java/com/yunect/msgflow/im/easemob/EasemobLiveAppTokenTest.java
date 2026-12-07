package com.yunect.msgflow.im.easemob;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.yunect.foundation.oidc.TrustedOidcTransport;
import static org.junit.jupiter.api.Assertions.*;

/** 只有人工显式启动时才访问测试应用；不记录凭据或令牌。 */
@EnabledIfSystemProperty(named="msgflow.easemob-live-test",matches="true")
class EasemobLiveAppTokenTest {
    @Test void obtainsAnAppTokenThroughTheRealAdapter() throws Exception {
        var origin=EasemobLiveTarget.origin(System.getenv("MSGFLOW_IM_TEST_ORIGIN"));
        var app=EasemobLiveTarget.appKey(System.getenv("MSGFLOW_IM_TEST_APPKEY"));
        String id=System.getenv("MSGFLOW_IM_TEST_CLIENT_ID"),secret=System.getenv("MSGFLOW_IM_TEST_CLIENT_SECRET");
        if(id==null||id.isBlank()||secret==null||secret.isBlank())throw new IllegalStateException("Missing test credentials");
        try(var transport=new TrustedOidcTransport(Map.of(origin,List.of()),Map.of())) {
            var tokens=new EasemobAppToken(origin,app[0],app[1],id,secret,transport,Clock.systemUTC());
            assertNotNull(tokens.get());
        }
    }
}
