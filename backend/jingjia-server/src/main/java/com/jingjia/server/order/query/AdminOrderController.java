package com.jingjia.server.order.query;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.server.order.quote.QuoteListResult;
import com.jingjia.server.order.quote.QuoteQueryService;
import com.jingjia.server.security.AdminAccess;
import com.jingjia.server.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 运营订单视图（规格 §6.11.3–6.11.4）。 */
@RestController
@RequestMapping("/api/v1/admin/orders")
public class AdminOrderController {

    private final OrderQueryService orders;
    private final QuoteQueryService quotes;
    private final AdminAccess adminAccess;

    public AdminOrderController(OrderQueryService orders, QuoteQueryService quotes,
                                AdminAccess adminAccess) {
        this.orders = orders;
        this.quotes = quotes;
        this.adminAccess = adminAccess;
    }

    @ModelAttribute
    public void authorize(@AuthenticationPrincipal Jwt jwt) {
        adminAccess.require(actorId(jwt));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<OrderListResult>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, orders.adminList(actorId(jwt), query)));
    }

    @GetMapping("/{orderId}")
    public ResponseEntity<ApiResponse<OrderDetail>> detail(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, orders.adminDetail(actorId(jwt), orderId)));
    }

    @GetMapping("/{orderId}/quotes")
    public ResponseEntity<ApiResponse<QuoteListResult>> quotes(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("orderId") String orderId,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, quotes.adminList(actorId(jwt), orderId, query)));
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
