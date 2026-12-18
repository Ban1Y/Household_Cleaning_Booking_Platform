package com.jingjia.server.availability;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cleaners")
public class CleanerAvailabilityController {

    private final CleanerAvailabilityService service;

    public CleanerAvailabilityController(CleanerAvailabilityService service) {
        this.service = service;
    }

    @GetMapping("/availability")
    public ResponseEntity<ApiResponse<CleanerAvailabilityResult>> availability(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        long actorId;
        try {
            actorId = Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.availability(actorId, query)));
    }
}
