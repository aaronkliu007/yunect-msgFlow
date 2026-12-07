package com.yunect.msgflow.im.easemob;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EasemobLiveTargetTest {
    @Test void acceptsOnlyVendorHttpsOriginAndStructuredAppKey() {
        assertEquals("https://a1.easemob.com",EasemobLiveTarget.origin("https://a1.easemob.com").toString());
        assertArrayEquals(new String[]{"org","app"},EasemobLiveTarget.appKey("org#app"));
        for(String value:new String[]{"http://a1.easemob.com","https://easemob.com.evil.test","https://a1.easemob.com:444","https://user@a1.easemob.com","https://a1.easemob.com/path","https://a1.easemob.com?x=1"})
            assertThrows(IllegalArgumentException.class,()->EasemobLiveTarget.origin(value));
        for(String value:new String[]{"org/app","org#app#other","org#","#app"})assertThrows(IllegalArgumentException.class,()->EasemobLiveTarget.appKey(value));
    }
}
