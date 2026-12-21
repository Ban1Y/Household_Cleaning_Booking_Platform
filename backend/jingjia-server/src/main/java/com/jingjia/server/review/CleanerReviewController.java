package com.jingjia.server.review;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cleaners/{cleanerId}/reviews")
public class CleanerReviewController {

    private final CleanerReviewService service;

    public CleanerReviewController(CleanerReviewService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<ReviewListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("cleanerId") String cleanerId,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.list(actorId(jwt), cleanerId, query)));
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
