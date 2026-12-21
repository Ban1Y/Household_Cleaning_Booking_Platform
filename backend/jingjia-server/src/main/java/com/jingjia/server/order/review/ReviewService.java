package com.jingjia.server.order.review;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
import com.jingjia.server.command.CommandExecutor;
import com.jingjia.server.command.CommandOutcome;
import com.jingjia.server.command.CommandResult;
import com.jingjia.server.command.CommandSpec;
import com.jingjia.server.order.OrderAccess;
import com.jingjia.server.order.OrderInputs;
import com.jingjia.server.order.OrderOperationRow;
import com.jingjia.server.order.OrderRow;
import com.jingjia.server.order.lifecycle.OrderLifecycleMapper;
import com.jingjia.server.review.ReviewMapper;
import com.jingjia.server.review.ReviewRow;
import com.jingjia.server.review.ReviewView;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** 订单评价创建与读取（规格 §4.7、§6.8）。 */
@Service
public class ReviewService {

    private final OrderLifecycleMapper orders;
    private final ReviewMapper reviews;
    private final UserMapper users;
    private final CommandExecutor commands;
    private final ObjectMapper objectMapper;

    public ReviewService(OrderLifecycleMapper orders,
                         ReviewMapper reviews,
                         UserMapper users,
                         CommandExecutor commands,
                         ObjectMapper objectMapper) {
        this.orders = orders;
        this.reviews = reviews;
        this.users = users;
        this.commands = commands;
        this.objectMapper = objectMapper;
    }

    public Role currentRole(long actorId) {
        return OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
    }

    public CommandResult create(long actorId, String rawOrderId, JsonNode body,
                                String key, String requestId) {
        OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
        long orderId = OrderInputs.id(rawOrderId);
        ReviewInputs.Input input = ReviewInputs.parse(body);
        OrderRow reference = orders.find(orderId);
        OrderAccess.requireVisible(reference, actorId, Role.EMPLOYER);

        Map<String, Object> digestBody = new LinkedHashMap<>();
        digestBody.put("rating", input.rating());
        digestBody.put("content", input.content());
        digestBody.put("tags", input.tags());
        digestBody.put("anonymous", input.anonymous());

        return commands.execute(
                CommandSpec.of("createReview", "POST",
                        "/api/v1/orders/" + orderId + "/review"),
                key,
                digestBody,
                requestId,
                () -> createLocked(actorId, reference.getCleanerId(), orderId, input, requestId),
                (who, resource) -> replayVisible(who, resource));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ReviewView get(long actorId, String rawOrderId) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        long orderId = OrderInputs.id(rawOrderId);
        OrderRow row = orders.find(orderId);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (user.getRole() != Role.ADMIN) {
            OrderAccess.requireVisible(row, actorId, user.getRole());
        }
        ReviewRow review = reviews.findByOrder(orderId);
        if (review == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return ReviewView.from(review, objectMapper);
    }

    private CommandOutcome<ReviewView> createLocked(long actorId, long cleanerId, long orderId,
                                                    ReviewInputs.Input input, String requestId) {
        orders.lockCleaner(cleanerId);
        OrderRow row = orders.lockOrder(orderId);
        OrderAccess.requireVisible(row, actorId, Role.EMPLOYER);
        OrderAccess.requireRole(actorId, users, Role.EMPLOYER);
        if (!"CLOSED".equals(row.getState())) {
            throw ApiException.of(ErrorCode.ORDER_STATE_CONFLICT);
        }
        if (reviews.lockByOrder(orderId) != null) {
            throw ApiException.of(ErrorCode.REVIEW_ALREADY_EXISTS);
        }
        LocalDateTime now = orders.dbNowUtc();
        ReviewRow review = new ReviewRow();
        review.setOrderId(orderId);
        review.setEmployerId(actorId);
        review.setCleanerId(row.getCleanerId());
        review.setRating(input.rating());
        review.setContent(input.content());
        review.setTags(objectMapper.writeValueAsString(input.tags()));
        review.setAnonymous(input.anonymous());
        review.setCreatedAt(now);
        try {
            reviews.insert(review);
        } catch (DuplicateKeyException e) {
            throw ApiException.of(ErrorCode.REVIEW_ALREADY_EXISTS);
        }

        OrderOperationRow operation = new OrderOperationRow();
        operation.setOrderId(orderId);
        operation.setAction("REVIEW_ORDER");
        operation.setQuoteId(null);
        operation.setActorId(actorId);
        operation.setPayloadSummary("REVIEW_ORDER rating=" + input.rating());
        operation.setRequestId(requestId);
        operation.setCreatedAt(now);
        orders.insertOperation(operation);

        ReviewView view = new ReviewView(
                String.valueOf(review.getId()),
                String.valueOf(orderId),
                input.rating(),
                input.content(),
                input.tags(),
                input.anonymous(),
                UtcTimes.format(now));
        return CommandOutcome.created(
                "/api/v1/orders/" + orderId + "/review", view, String.valueOf(orderId));
    }

    private boolean replayVisible(long actorId, String resourceId) {
        if (resourceId == null) {
            return false;
        }
        try {
            OrderRow row = orders.find(Long.parseLong(resourceId));
            return OrderAccess.visible(row, actorId, Role.EMPLOYER);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
