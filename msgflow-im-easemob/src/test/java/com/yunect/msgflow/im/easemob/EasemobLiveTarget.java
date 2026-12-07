package com.yunect.msgflow.im.easemob;

import java.net.URI;
import java.util.Locale;

/** 仅用于交互式测试应用预检，不作为生产域名策略。 */
final class EasemobLiveTarget {
    private EasemobLiveTarget() { }
    static URI origin(String value) {
        try {
            var uri=URI.create(value);String host=uri.getHost();
            if(!"https".equalsIgnoreCase(uri.getScheme())||host==null||!host.toLowerCase(Locale.ROOT).matches("[a-z0-9-]+(?:\\.[a-z0-9-]+)*\\.easemob\\.com")
                    ||uri.getUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||!(uri.getPort()==-1||uri.getPort()==443)
                    ||!(uri.getRawPath().isEmpty()||uri.getRawPath().equals("/")))throw new IllegalArgumentException();
            return URI.create("https://"+host.toLowerCase(Locale.ROOT));
        } catch(RuntimeException invalid){throw new IllegalArgumentException("Invalid test IM origin");}
    }
    static String[] appKey(String value) {
        if(value==null||!value.matches("[A-Za-z0-9_-]{1,64}#[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid test AppKey");
        return value.split("#",2);
    }
}
