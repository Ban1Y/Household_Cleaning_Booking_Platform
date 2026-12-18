package com.jingjia.server.web;

import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 拒绝不该出现的幂等键。
 *
 * <p>幂等键分四类用法（公共契约 §5.1），本片只涉及其中一类：
 * <b>NOT_SUPPORTED_AUTH</b> —— 注册与登录**不接受**幂等键，携带就返回 400。
 * 理由：注册的重复由 loginName 唯一性兜住（409），而登录每次都可能签发新令牌，
 * 本来就不承诺"同样的响应"，套一层幂等缓存反而会骗客户端。
 *
 * <p>这类校验放过滤器的原因和大小闸门一样：它是**请求头层面**的准入，
 * 跟业务无关。放进 Controller 会让那一层出现第一个判断，开始长成第二份业务逻辑。
 *
 * <p>规格 §3.4：注册、登录、所有 GET、删除对话、AI 预约草稿**不接受**幂等键，
 * 携带即 {@code 400 INVALID_ARGUMENT}，{@code field="/headers/Idempotency-Key"}，
 * 字段级子码 {@code NOT_ALLOWED}（不是业务码）。
 */
@Component
@Order(IdempotencyKeyNotSupportedFilter.FILTER_ORDER)
public class IdempotencyKeyNotSupportedFilter extends OncePerRequestFilter {

    /** 排在编号（-200）、大小闸门（-190）之后，安全链（-100）之前。 */
    public static final int FILTER_ORDER = -180;

    private static final String HEADER_NAME = "Idempotency-Key";

    /** 明确不接受幂等键的固定路径（不含 GET / DELETE 对话，另按方法/正则判断）。 */
    private static final Set<String> NOT_SUPPORTED_PATHS = Set.of(
            "/api/v1/auth/register",
            "/api/v1/auth/login",
            "/api/v1/ai/booking-drafts");

    private static final Pattern DELETE_CONVERSATION = Pattern.compile("^/api/v1/ai/conversations/[^/]+$");

    private final ApiErrorWriter writer;

    public IdempotencyKeyNotSupportedFilter(ApiErrorWriter writer) {
        this.writer = writer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            uri = uri.substring(contextPath.length());
        }
        String method = request.getMethod();
        boolean rejectsKey = "GET".equals(method)
                || NOT_SUPPORTED_PATHS.contains(uri)
                || ("DELETE".equals(method) && DELETE_CONVERSATION.matcher(uri).matches());
        if (rejectsKey && request.getHeader(HEADER_NAME) != null) {
            writer.write(request, response, ErrorCode.INVALID_ARGUMENT, "请求头不合法",
                    List.of(FieldErrors.notAllowed(FieldErrors.headerPath(HEADER_NAME), "该操作不接受幂等键")),
                    Map.of());
            return;
        }
        chain.doFilter(request, response);
    }
}
