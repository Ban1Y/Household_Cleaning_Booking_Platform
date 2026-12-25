package com.jingjia.server.knowledge;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.command.CommandResponses;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.databind.JsonNode;

import java.util.HashSet;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/admin/knowledge-documents")
public class KnowledgeController {

    private final KnowledgeService service;
    private final AdminAccess adminAccess;

    public KnowledgeController(KnowledgeService service, AdminAccess adminAccess) {
        this.service = service;
        this.adminAccess = adminAccess;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        adminAccess.require(actorId(jwt));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<KnowledgeDocumentListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.list(actorId(jwt), query)));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<JsonNode>> upload(
            @AuthenticationPrincipal Jwt jwt,
            @RequestPart(value = "file", required = false) MultipartFile file,
            @RequestParam MultiValueMap<String, String> form,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) throws Exception {
        long actorId = actorId(jwt);
        if (request.getQueryString() != null) {
            throw ApiException.invalid(FieldErrors.notAllowed("/query", "上传不接受查询参数"));
        }
        Set<String> seen = new HashSet<>();
        for (Part part : request.getParts()) {
            String name = part.getName();
            if (!KnowledgeInputs.UPLOAD_PARTS.contains(name)) {
                throw ApiException.invalid(FieldErrors.unknownField("/" + name, "未知上传部分"));
            }
            if (!seen.add(name)) {
                throw ApiException.invalid(FieldErrors.duplicate("/" + name, "上传部分不可重复"));
            }
        }
        return CommandResponses.toEntity(
                service.upload(actorId, file, form, key,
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
