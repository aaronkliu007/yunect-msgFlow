package com.yunect.msgflow.im.easemob;

import java.net.URI;
import org.springframework.web.util.UriComponentsBuilder;

/** 只接受受信部署配置的固定 HTTPS 源和应用路径。 */
final class EasemobEndpoint {
    private final URI origin;private final String org,app;
    EasemobEndpoint(URI origin,String org,String app){
        if(origin==null||!"https".equalsIgnoreCase(origin.getScheme())||origin.getHost()==null||origin.getRawUserInfo()!=null||origin.getRawQuery()!=null||origin.getRawFragment()!=null
            ||!(origin.getRawPath()==null||origin.getRawPath().isEmpty()||"/".equals(origin.getRawPath()))||origin.getPort()==0||origin.getPort()>65535
            ||org==null||!org.matches("[A-Za-z0-9_-]{1,64}")||app==null||!app.matches("[A-Za-z0-9_-]{1,64}"))throw new IllegalArgumentException("Invalid IM endpoint");
        this.origin=origin;this.org=org;this.app=app;
    }
    URI uri(String... suffix){var b=UriComponentsBuilder.fromUri(origin).pathSegment(org,app);for(var value:suffix)b.pathSegment(value);return b.build().encode().toUri();}
    static boolean user(String value){return value!=null&&value.matches("[a-z0-9_.-]{1,64}");}
    static boolean token(String value){return value!=null&&value.length()<=8192&&value.matches("[A-Za-z0-9._~+/-]+=*");}
}
