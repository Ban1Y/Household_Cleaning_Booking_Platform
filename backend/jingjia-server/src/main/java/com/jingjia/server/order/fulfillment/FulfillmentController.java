package com.jingjia.server.order.fulfillment;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.command.CommandResponses;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

@RestController
@RequestMapping("/api/v1/orders")
public class FulfillmentController {

    private final FulfillmentService service;

    public FulfillmentController(FulfillmentService service) {
        this.service = service;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        service.currentRole(actorId(jwt));
    }

    @PostMapping("/{orderId}/start")
    public ResponseEntity<ApiResponse<JsonNode>> start(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.start(actorId(jwt), orderId, body, key,
                        RequestIdFilter.currentRequestId(request)),
                request);
    }

    @PostMapping("/{orderId}/complete")
    public ResponseEntity<ApiResponse<JsonNode>> complete(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.complete(actorId(jwt), orderId, body, key,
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
