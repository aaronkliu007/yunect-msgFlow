package com.yunect.msgflow.app;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DraftHandoffLinkTest {
    @Test void allowsOnlyConfiguredSafeOriginsAndBoundedIdentifiers(){
        for(String origin:new String[]{"javascript:alert(1)","https://user@devflow.test","https://devflow.test/path","https://devflow.test?x=y","http://devflow.test","https://devflow.test#x"})
            assertThrows(IllegalArgumentException.class,()->new DraftHandoffLink(origin));
        var links=new DraftHandoffLink("https://devflow.test");var id=UUID.randomUUID();
        assertEquals("https://devflow.test/#/discussion-draft?tenant=%E7%A7%9F%E6%88%B7&project=%E9%A1%B9%E7%9B%AE&id="+id,links.url("租户","项目",id));
        assertEquals("https://devflow.test/#/work-item?tenant=%E7%A7%9F%E6%88%B7&project=%E9%A1%B9%E7%9B%AE&id="+id,links.workItemUrl("租户","项目",id));
        for(String segment:new String[]{"..","a/b","a\\b","a%2Fb"," x","x\n"})assertThrows(IllegalArgumentException.class,()->links.url("tenant",segment,id));
        assertTrue(new DraftHandoffLink("http://127.0.0.1:8080").url("t","p",id).startsWith("http://127.0.0.1:8080/"));
    }
}
