package com.yunect.msgflow.app;

import com.yunect.msgflow.core.JdbcDirectoryAdministrators;
import com.yunect.msgflow.core.JdbcEmployeeDirectory;
import java.util.HashSet;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** 引导名单只属于 msgFlow；后续目录角色保存在本产品数据库。 */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(prefix="msgflow.core",name={"storage.enabled","directory.enabled"},havingValue="true")
class DirectoryAdministrationConfiguration {
    @Bean JdbcDirectoryAdministrators directoryAdministrators(@Qualifier("dataSource") DataSource dataSource,Environment env) {
        var configured=env.getRequiredProperty("msgflow.directory.administrators");
        var allowed=new HashSet<String>();
        for(String entry:configured.split(";",-1)) {
            int separator=entry.indexOf(':');
            if(separator<1||separator==entry.length()-1||entry.length()>384||!entry.substring(0,separator).matches("[A-Za-z0-9_-]{1,128}")
                ||entry.substring(separator+1).isBlank()||entry.chars().anyMatch(Character::isISOControl)||!allowed.add(entry)||allowed.size()>100)
                throw new IllegalArgumentException("Invalid directory administrator configuration");
        }
        return new JdbcDirectoryAdministrators(dataSource,actor->{
            var authentication=SecurityContextHolder.getContext().getAuthentication();
            return authentication instanceof JwtAuthenticationToken token&&EmployeeIdentity.fromAuthentication(token).filter(actor::equals).isPresent();
        },actor->allowed.contains(actor.tenantId()+":"+actor.subjectId()));
    }
    @Bean JdbcEmployeeDirectory employeeDirectory(@Qualifier("dataSource") DataSource dataSource,JdbcDirectoryAdministrators administrators){
        return new JdbcEmployeeDirectory(dataSource,administrators);
    }
}
