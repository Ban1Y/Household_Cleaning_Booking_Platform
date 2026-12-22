package com.jingjia.server.ai;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/ai/booking-drafts")
public class BookingDraftController {

    private final BookingDraftService service;

    public BookingDraftController(BookingDraftService service) {
        this.service = service;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        service.requireEmployer(actorId(jwt));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<Map<String, Object>>> parse(
            @AuthenticationPrincipal Jwt jwt,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.parse(actorId(jwt), body, key)));
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
