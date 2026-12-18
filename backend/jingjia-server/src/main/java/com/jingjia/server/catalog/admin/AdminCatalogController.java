package com.jingjia.server.catalog.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.catalog.ServiceItemListResult;
import com.jingjia.server.command.CommandResponses;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/admin/service-items")
public class AdminCatalogController {

    private final AdminCatalogService service;
    private final AdminAccess access;

    public AdminCatalogController(AdminCatalogService service, AdminAccess access) {
        this.service = service;
        this.access = access;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        access.require(actorId(jwt));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ServiceItemListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.list(actorId(jwt), query)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JsonNode>> create(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.write(actorId(jwt), null, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PatchMapping("/{serviceItemId}")
    public ResponseEntity<ApiResponse<JsonNode>> update(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("serviceItemId") String serviceItemId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.write(actorId(jwt), serviceItemId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
