package com.jingjia.server.order.quote;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandResponses;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/orders/{orderId}/quotes")
public class QuoteController {

    private final QuoteService service;
    private final QuoteQueryService queries;

    public QuoteController(QuoteService service, QuoteQueryService queries) {
        this.service = service;
        this.queries = queries;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        if (!"POST".equals(request.getMethod())) {
            return;
        }
        String uri = request.getRequestURI();
        Role required = uri.endsWith("/withdraw") || uri.matches(".*/quotes$")
                ? Role.CLEANER : Role.EMPLOYER;
        service.currentRole(actorId(jwt), required);
    }

    @GetMapping
    public ResponseEntity<ApiResponse<QuoteListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, queries.list(actorId(jwt), orderId, query)));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JsonNode>> submit(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.submit(actorId(jwt), orderId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PostMapping("/{quoteId}/confirm")
    public ResponseEntity<ApiResponse<JsonNode>> confirm(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @PathVariable("quoteId") String quoteId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.confirm(actorId(jwt), orderId, quoteId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PostMapping("/{quoteId}/reject")
    public ResponseEntity<ApiResponse<JsonNode>> reject(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @PathVariable("quoteId") String quoteId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.reject(actorId(jwt), orderId, quoteId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PostMapping("/{quoteId}/withdraw")
    public ResponseEntity<ApiResponse<JsonNode>> withdraw(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @PathVariable("quoteId") String quoteId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.withdraw(actorId(jwt), orderId, quoteId, body, key,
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
