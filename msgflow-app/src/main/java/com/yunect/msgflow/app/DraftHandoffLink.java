package com.yunect.msgflow.app;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Builds only a configured DevFlow origin and non-sensitive, validated fragment identifiers. */
final class DraftHandoffLink {
    private final String origin;
    DraftHandoffLink(String configured) {
        URI uri;
        try {uri=URI.create(Objects.requireNonNull(configured));} catch(RuntimeException invalid){throw new IllegalArgumentException("Invalid DevFlow web origin");}
        String host=uri.getHost(),scheme=uri.getScheme();
        boolean local=host!=null&&Set.of("localhost","127.0.0.1","::1","[::1]").contains(host.toLowerCase(Locale.ROOT));
        if(host==null||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||uri.getPort()==0||uri.getPort()>65535
            ||!(uri.getRawPath()==null||uri.getRawPath().isEmpty()||"/".equals(uri.getRawPath()))
            ||!("https".equalsIgnoreCase(scheme)||local&&"http".equalsIgnoreCase(scheme)))throw new IllegalArgumentException("Invalid DevFlow web origin");
        String ascii=uri.toASCIIString();this.origin=ascii.endsWith("/")?ascii.substring(0,ascii.length()-1):ascii;
    }
    String url(String tenant,String project,UUID id) {
        return url("discussion-draft",tenant,project,id);
    }
    String workItemUrl(String tenant,String project,UUID id) {
        return url("work-item",tenant,project,id);
    }
    String origin() { return origin; }
    private String url(String route,String tenant,String project,UUID id) {
        if(!segment(tenant)||!segment(project)||id==null)throw new IllegalArgumentException("Invalid draft destination");
        return origin+"/#/"+route+"?tenant="+encode(tenant)+"&project="+encode(project)+"&id="+id;
    }
    private static String encode(String value){return URLEncoder.encode(value,StandardCharsets.UTF_8).replace("+","%20");}
    private static boolean segment(String value){return value!=null&&!value.isBlank()&&value.length()<=128&&value.equals(value.strip())&&!value.equals(".")&&!value.equals("..")
        &&value.indexOf('/')<0&&value.indexOf('\\')<0&&value.indexOf('%')<0&&value.chars().noneMatch(Character::isISOControl);}
}
