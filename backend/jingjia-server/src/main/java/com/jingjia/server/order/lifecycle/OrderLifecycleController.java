package com.jingjia.server.order.lifecycle;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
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
public class OrderLifecycleController {

    private final OrderLifecycleService service;

    public OrderLifecycleController(OrderLifecycleService service) {
        this.service = service;
    }

    /** 在请求体绑定前校验角色：错误角色不被未知字段/畸形 JSON 抢先改报 400。 */
    @ModelAttribute
    public void authorizeBeforeBody(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request) {
        long actorId = actorId(jwt);
        String uri = request.getRequestURI();
        Role required = uri.endsWith("/cancel") || uri.endsWith("/close")
                ? Role.EMPLOYER : Role.CLEANER;
        service.currentRole(actorId, required);
    }

    @PostMapping("/{orderId}/accept")
    public ResponseEntity<ApiResponse<JsonNode>> accept(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.ACCEPT, body, key, request);
    }

    @PostMapping("/{orderId}/decline")
    public ResponseEntity<ApiResponse<JsonNode>> decline(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.DECLINE, body, key, request);
    }

    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<ApiResponse<JsonNode>> cancel(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.CANCEL, body, key, request);
    }

    @PostMapping("/{orderId}/depart")
    public ResponseEntity<ApiResponse<JsonNode>> depart(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.DEPART, body, key, request);
    }

    @PostMapping("/{orderId}/arrive")
    public ResponseEntity<ApiResponse<JsonNode>> arrive(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.ARRIVE, body, key, request);
    }

    @PostMapping("/{orderId}/close")
    public ResponseEntity<ApiResponse<JsonNode>> close(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestBody JsonNode body,
            @RequestHeader(value = "Idempotency-Key", required = false) String key,
            HttpServletRequest request) {
        return command(jwt, orderId, OrderAction.CLOSE, body, key, request);
    }

    private ResponseEntity<ApiResponse<JsonNode>> command(Jwt jwt, String orderId, OrderAction action,
                                                          JsonNode body, String key,
                                                          HttpServletRequest request) {
        return CommandResponses.toEntity(
                service.execute(actorId(jwt), orderId, action, body, key,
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
