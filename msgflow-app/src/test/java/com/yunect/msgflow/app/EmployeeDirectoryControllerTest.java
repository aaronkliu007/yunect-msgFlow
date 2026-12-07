package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmployeeDirectoryControllerTest {
    @Test void directoryChangesUseVerifiedActorAndProductAuthorization() {
        var employees=mock(EmployeeDirectory.class);var roles=mock(DirectoryRoleManagement.class);var authorization=mock(DirectoryAdministration.class);
        var controller=new EmployeeDirectoryController(employees,roles,authorization);
        var jwt=Jwt.withTokenValue("test").header("alg","none").issuer("https://id.test").subject("admin").audience(List.of("msgflow-api"))
            .claim("client_id","desktop").claim("tenant_id","tenant").claim("sid","session").build();
        var auth=new JwtAuthenticationToken(jwt,List.of());var actor=new ChatIdentity("https://id.test","tenant","admin");
        when(authorization.canManage(actor)).thenReturn(true);assertTrue(controller.capability(auth).getBody().get("manage"));
        var record=new EmployeeDirectory.Employee("bob","小李","研发",true,0);
        var input=new EmployeeDirectoryController.EmployeeInput("bob","小李","研发",true,0L);
        when(employees.find(actor,"bob")).thenReturn(java.util.Optional.of(record));assertEquals("bob",controller.find(auth,"bob").getBody().subjectId());
        assertEquals(HttpStatus.NOT_FOUND,controller.find(auth,"missing").getStatusCode());
        when(employees.save(actor,record)).thenReturn(new EmployeeDirectory.Employee("bob","小李","研发",true,1));
        var result=controller.save(auth,input);assertEquals(HttpStatus.OK,result.getStatusCode());assertEquals(1,result.getBody().version());assertTrue(result.getHeaders().getCacheControl().contains("no-store"));
        doThrow(new DirectoryConflictException()).when(employees).save(actor,record);assertEquals(HttpStatus.CONFLICT,controller.save(auth,input).getStatusCode());
        doThrow(new SecurityException()).when(employees).save(actor,record);assertEquals(HttpStatus.FORBIDDEN,controller.save(auth,input).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN,controller.save(null,input).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.save(auth,null).getStatusCode());
        assertEquals(HttpStatus.BAD_REQUEST,controller.save(auth,new EmployeeDirectoryController.EmployeeInput("bob","小李","研发",null,null)).getStatusCode());
        assertEquals(HttpStatus.NO_CONTENT,controller.setRole(auth,new EmployeeDirectoryController.RoleInput("bob",true)).getStatusCode());
        verify(roles).set(actor,"bob",true);
    }
}
