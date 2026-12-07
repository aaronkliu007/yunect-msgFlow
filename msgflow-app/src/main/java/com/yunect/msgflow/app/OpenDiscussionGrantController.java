package com.yunect.msgflow.app;

import com.yunect.msgflow.workflow.api.DiscussionCreationConflictException;
import com.yunect.msgflow.workflow.api.DiscussionLinks;
import com.yunect.msgflow.workflow.api.OpenDiscussionGrants;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

/** 用户明确发起授权，产品 API Key 只能读取本产品获准的讨论。 */
@RestController
@ConditionalOnProperty(prefix="msgflow.modules.workflow.open-grants",name="enabled",havingValue="true")
final class OpenDiscussionGrantController {
    private final OpenDiscussionGrants grants;private final String client;private final String productOrigin;
    OpenDiscussionGrantController(OpenDiscussionGrants grants,@Value("${msgflow.openapi.client-id}") String client,@Value("${msgflow.openapi.client-origin}") String productOrigin){
        this.grants=java.util.Objects.requireNonNull(grants);this.client=client;var uri=java.net.URI.create(productOrigin);
        if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawQuery()!=null||uri.getRawFragment()!=null||!(uri.getRawPath()==null||uri.getRawPath().isEmpty()))throw new IllegalArgumentException("Invalid product origin");this.productOrigin=productOrigin;
    }
    record Create(UUID id,String secret,List<String> messageIds,String text) { @Override public String toString(){return "Create[redacted]";} }
    record Read(UUID id,String secret) { @Override public String toString(){return "Read[redacted]";} }
    record Complete(UUID id,String secret,String tenantId,String projectId,UUID workItemId) { @Override public String toString(){return "Complete[redacted]";} }
    record Query(String tenantId,String projectId,UUID workItemId) { }
    @GetMapping("/api/discussion-grants/capability") ResponseEntity<java.util.Map<String,String>> capability(JwtAuthenticationToken auth) {
        if(EmployeeIdentity.fromAuthentication(auth).isEmpty())return failure(HttpStatus.FORBIDDEN);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(java.util.Map.of("productOrigin",productOrigin));
    }
    @PostMapping("/api/conversations/{conversationId}/discussion-grants") ResponseEntity<Void> create(JwtAuthenticationToken auth,@PathVariable String conversationId,@RequestBody Create input) {
        var actor=EmployeeIdentity.fromAuthentication(auth);if(actor.isEmpty())return failure(HttpStatus.FORBIDDEN);
        try{if(input==null||input.messageIds()==null||input.messageIds().stream().anyMatch(java.util.Objects::isNull))throw new IllegalArgumentException("Invalid selection");
            return grants.create(actor.get(),input.id(),input.secret(),client,new DiscussionLinks.Source(conversationId,input.messageIds()),input.text())?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);
        }catch(DiscussionCreationConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/open-api/v1/discussion-grants/read") ResponseEntity<OpenDiscussionGrants.Draft> read(@AuthenticationPrincipal OpenApiClient product,@RequestBody Read input) {
        if(product==null)return failure(HttpStatus.UNAUTHORIZED);if(!client.equals(product.clientId()))return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid grant");
            return grants.read(product.clientId(),product.tenantId(),input.id(),input.secret()).map(draft->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(draft)).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        }catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/open-api/v1/discussion-grants/complete") ResponseEntity<Void> complete(@AuthenticationPrincipal OpenApiClient product,@RequestBody Complete input) {
        if(product==null)return failure(HttpStatus.UNAUTHORIZED);if(!client.equals(product.clientId()))return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid grant");var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem(productOrigin,input.tenantId(),input.projectId(),input.workItemId());
            return grants.complete(product.clientId(),product.tenantId(),input.id(),input.secret(),item)?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);
        }catch(com.yunect.msgflow.workflow.api.DiscussionLinkConflictException conflict){return failure(HttpStatus.CONFLICT);}
        catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/open-api/v1/discussion-grants/publish") ResponseEntity<Void> publish(@AuthenticationPrincipal OpenApiClient product,@RequestBody Complete input) {
        if(product==null)return failure(HttpStatus.UNAUTHORIZED);if(!client.equals(product.clientId()))return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid grant");var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem(productOrigin,input.tenantId(),input.projectId(),input.workItemId());
            return grants.publish(product.clientId(),product.tenantId(),input.id(),input.secret(),item)?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():failure(HttpStatus.NOT_FOUND);
        }catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    @PostMapping("/open-api/v1/work-item-discussion-source") ResponseEntity<DiscussionLinks.Source> source(@AuthenticationPrincipal OpenApiClient product,@RequestBody Query input) {
        if(product==null)return failure(HttpStatus.UNAUTHORIZED);if(!client.equals(product.clientId()))return failure(HttpStatus.FORBIDDEN);
        try{if(input==null)throw new IllegalArgumentException("Invalid work item");var item=new com.yunect.msgflow.workflow.api.ExternalDiscussionLinks.WorkItem(productOrigin,input.tenantId(),input.projectId(),input.workItemId());
            return grants.source(product.tenantId(),item).map(value->ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value)).orElseGet(()->failure(HttpStatus.NOT_FOUND));
        }catch(IllegalArgumentException invalid){return failure(HttpStatus.BAD_REQUEST);}
        catch(IllegalStateException unavailable){return failure(HttpStatus.SERVICE_UNAVAILABLE);}
    }
    private static <T> ResponseEntity<T> failure(HttpStatus status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
}
