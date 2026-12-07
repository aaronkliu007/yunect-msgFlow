package com.yunect.msgflow.app;

import com.yunect.msgflow.core.api.ContactDirectory;
import com.yunect.msgflow.core.api.EmployeeDirectory;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/contacts")
@ConditionalOnProperty(prefix="msgflow.core",name={"direct.enabled","directory.enabled"},havingValue="true")
final class ContactDirectoryController {
    private final ContactDirectory directory;
    ContactDirectoryController(ContactDirectory directory){this.directory=directory;}
    @GetMapping("/capability") ResponseEntity<Map<String,Boolean>> capability(JwtAuthenticationToken authentication) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {boolean available=!(directory instanceof EmployeeDirectory employees)||employees.active(actor.get());
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of("available",available));
        } catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @GetMapping ResponseEntity<ContactDirectory.Page> search(JwtAuthenticationToken authentication,@RequestParam String keyword,@RequestParam(required=false) String after) {
        var actor=EmployeeIdentity.fromAuthentication(authentication);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try {
            if(!valid(keyword,128)||!keyword.equals(keyword.strip())||(after!=null&&!valid(after,512)))throw new IllegalArgumentException("Invalid contact query");
            var page=directory.search(actor.get(),keyword,after);var seen=new HashSet<String>();
            if(page==null||page.items()==null||page.items().size()>20||(page.nextCursor()!=null&&!valid(page.nextCursor(),512)))throw new IllegalStateException("Invalid contact directory page");
            for(var entry:page.items()) {
                if(entry==null||!valid(entry.subjectId(),255)||!valid(entry.displayName(),255)||entry.organization()==null||entry.organization().length()>255
                    ||entry.organization().chars().anyMatch(Character::isISOControl)||!seen.add(entry.subjectId()))throw new IllegalStateException("Invalid contact directory page");
            }
            var entries=page.items().stream().filter(entry->!actor.get().subjectId().equals(entry.subjectId())).toList();
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ContactDirectory.Page(List.copyOf(entries),page.nextCursor()));
        } catch(SecurityException denied){return failure(HttpStatus.FORBIDDEN);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static boolean valid(String value,int max){return value!=null&&!value.isBlank()&&value.length()<=max&&value.chars().noneMatch(Character::isISOControl);}
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
