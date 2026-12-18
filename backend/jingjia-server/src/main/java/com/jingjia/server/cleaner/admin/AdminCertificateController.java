package com.jingjia.server.cleaner.admin;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.command.CommandResponses;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@RestController
@RequestMapping("/api/v1/admin/certificates")
public class AdminCertificateController {

    private final AdminCertificateService service;
    private final AdminAccess access;

    public AdminCertificateController(AdminCertificateService service, AdminAccess access) {
        this.service = service;
        this.access = access;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        access.require(actorId(jwt));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<AdminCertificateListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.list(actorId(jwt), query)));
    }

    @GetMapping("/{certificateId}")
    public ResponseEntity<ApiResponse<AdminCertificateView>> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("certificateId") String certificateId,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.get(actorId(jwt), certificateId)));
    }

    @GetMapping("/{certificateId}/file")
    public ResponseEntity<byte[]> file(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("certificateId") String certificateId) {
        CertificateFile file = service.file(actorId(jwt), certificateId);
        String encodedName = URLEncoder.encode(file.fileName(), StandardCharsets.UTF_8)
                .replace("+", "%20");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename*=UTF-8''" + encodedName)
                .cacheControl(CacheControl.noStore())
                .body(file.bytes());
    }

    @PostMapping("/{certificateId}/approve")
    public ResponseEntity<ApiResponse<JsonNode>> approve(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("certificateId") String certificateId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.approve(actorId(jwt), certificateId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PostMapping("/{certificateId}/reject")
    public ResponseEntity<ApiResponse<JsonNode>> reject(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("certificateId") String certificateId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.reject(actorId(jwt), certificateId, body, key,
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
