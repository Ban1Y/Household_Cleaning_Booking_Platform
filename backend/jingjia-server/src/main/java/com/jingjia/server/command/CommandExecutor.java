package com.jingjia.server.command;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.ApiResponse;
import com.jingjia.server.web.UtcTimes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 统一命令入口：幂等机制的落点（净家规格 §3.4 / §3.5）。所有要求幂等的写命令都从这里过。
 *
 * <p>流程：
 * <ol>
 *   <li>身份只从安全上下文取；键按 {@code ^[A-Za-z0-9_-]{8,64}$} 校验；</li>
 *   <li>算摘要、查成功记录；命中后先复核结果对象当前可见（不可见 404），再比摘要（不同 409）；</li>
 *   <li>未命中才开新事务：登记占位 → 业务动作 → 回填完整成功信封，同事务提交或回滚。</li>
 * </ol>
 *
 * <p>业务失败或锁等待超时：整笔事务回滚，不保留幂等行；
 * 锁等待超时 → 503 {@code RETRYABLE_STORAGE_ERROR}（retryable=true）。
 */
@Component
public class CommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(CommandExecutor.class);

    private static final int MAX_REGISTRATION_ROUNDS = 3;

    private final IdempotencyMapper idempotencyMapper;
    private final RequestDigest requestDigest;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate freshReadTx;

    public CommandExecutor(IdempotencyMapper idempotencyMapper,
                           RequestDigest requestDigest,
                           ObjectMapper objectMapper,
                           PlatformTransactionManager transactionManager) {
        this.idempotencyMapper = idempotencyMapper;
        this.requestDigest = requestDigest;
        this.objectMapper = objectMapper;
        this.writeTx = new TransactionTemplate(transactionManager);
        this.freshReadTx = new TransactionTemplate(transactionManager);
        this.freshReadTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 跑一条命令。
     *
     * @param spec       命令身份（operationId + method + path）
     * @param rawKey     请求头 {@code Idempotency-Key} 原始值
     * @param body       已通过字段校验的请求体对象；没有 body 传 null
     * @param requestId  本次请求编号
     * @param action     业务动作，只在未命中时执行，与登记、回填同事务
     * @param visibility 可见性复核，只在命中重放时执行
     * @return 新执行结果或重放历史结果
     */
    public <T> CommandResult execute(CommandSpec spec, String rawKey, Object body, String requestId,
                                     CommandAction<T> action, ReplayVisibility visibility) {

        long actorId = currentActorId();
        IdempotencyKey key = IdempotencyKey.parse(rawKey);
        String digest = requestDigest.compute(spec, body);
        return executeWithDigest(actorId, spec, key, digest, requestId, action, visibility);
    }

    /**
     * 跑一条带内容哈希的命令（multipart 上传等）：摘要为
     * {@code SHA-256(method + path + SHA-256(canonicalJson(content)))}，其余流程与 {@link #execute} 相同。
     */
    public <T> CommandResult executeWithContentHash(CommandSpec spec, String rawKey, Object content,
                                                    String requestId, CommandAction<T> action,
                                                    ReplayVisibility visibility) {
        long actorId = currentActorId();
        IdempotencyKey key = IdempotencyKey.parse(rawKey);
        String digest = requestDigest.computeWithContentHash(spec, content);
        return executeWithDigest(actorId, spec, key, digest, requestId, action, visibility);
    }

    private <T> CommandResult executeWithDigest(long actorId, CommandSpec spec, IdempotencyKey key, String digest,
                                                String requestId, CommandAction<T> action,
                                                ReplayVisibility visibility) {
        IdempotencyRecord existing = idempotencyMapper.findByScope(actorId, spec.operationId(), key.value());
        if (existing != null) {
            return replay(existing, digest, spec, visibility);
        }

        return runRegistrationRounds(actorId, spec, key, digest, requestId, action, visibility);
    }

    // ------------------------------------------------------------------ 未命中的主流程

    private <T> CommandResult runRegistrationRounds(long actorId, CommandSpec spec, IdempotencyKey key,
                                                    String digest, String requestId, CommandAction<T> action,
                                                    ReplayVisibility visibility) {
        for (int round = 1; round <= MAX_REGISTRATION_ROUNDS; round++) {
            try {
                CommandResult result = writeTx.execute(
                        status -> attemptWrite(actorId, spec, key, digest, requestId, action));
                log.info("命令执行成功 operation={} actorId={} requestId={} 轮次={}",
                        spec.operationId(), actorId, requestId, round);
                return result;

            } catch (IdempotencyCollision collision) {
                log.info("幂等键已被并发请求占用，转入重读 operation={} actorId={} requestId={} 轮次={}",
                        spec.operationId(), actorId, requestId, round);
                IdempotencyRecord winner = freshReadTx.execute(
                        status -> idempotencyMapper.findByScope(actorId, spec.operationId(), key.value()));
                if (winner != null) {
                    return replay(winner, digest, spec, visibility);
                }
                log.info("占用者已回滚，重试登记 operation={} actorId={} 轮次={}",
                        spec.operationId(), actorId, round);

            } catch (PessimisticLockingFailureException e) {
                log.warn("登记锁等待超时 operation={} actorId={} requestId={}", spec.operationId(), actorId, requestId);
                throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
            }
        }
        log.warn("登记轮次用尽 operation={} actorId={} requestId={}", spec.operationId(), actorId, requestId);
        throw ApiException.of(ErrorCode.RETRYABLE_STORAGE_ERROR);
    }

    private <T> CommandResult attemptWrite(long actorId, CommandSpec spec, IdempotencyKey key, String digest,
                                           String requestId, CommandAction<T> action) {

        IdempotencyRecord record = new IdempotencyRecord(
                actorId, spec.operationId(), key.value(), digest);
        record.setResponseCode(IdempotencyRecord.PLACEHOLDER_RESPONSE_CODE);
        record.setResponseLocation(null);
        record.setResponseJson(IdempotencyRecord.PLACEHOLDER_RESPONSE_JSON);
        record.setResourceId(null);
        // 规格 §3.4：幂等记录不设置过期清理，keep_until 永远为空
        record.setKeepUntil(null);
        record.setCreatedAt(UtcTimes.nowUtc());

        try {
            idempotencyMapper.insertPlaceholder(record);
        } catch (DuplicateKeyException e) {
            // try 范围仅限这一句：业务动作自身撞唯一键时不能被误判为幂等冲突
            throw new IdempotencyCollision(e);
        }

        CommandOutcome<T> outcome = action.run();

        Object data = outcome.data();
        JsonNode dataNode = data == null ? null : objectMapper.valueToTree(data);
        record.setResponseCode(outcome.httpStatus());
        record.setResponseLocation(outcome.location());
        record.setResponseJson(envelope(requestId, dataNode));
        record.setResourceId(outcome.resourceId());
        idempotencyMapper.complete(record);

        return new CommandResult(outcome.httpStatus(), outcome.location(), dataNode, false, null);
    }

    // ------------------------------------------------------------------ 重放

    private CommandResult replay(IdempotencyRecord record, String digest, CommandSpec spec,
                                 ReplayVisibility visibility) {
        // ① 先复核可见性（不可见统一隐藏，404 且不返回旧 data）
        boolean visible = visibility.isVisibleTo(record.getActorId(), record.getResourceId());
        if (!visible) {
            log.info("重放前复核不通过：结果对象已不可见 operation={} actorId={} resourceId={}",
                    spec.operationId(), record.getActorId(), record.getResourceId());
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }

        // ② 再比摘要（同键不同 hash → 409）
        if (!digest.equals(record.getRequestHash())) {
            log.info("同键异摘要 operation={} actorId={}", spec.operationId(), record.getActorId());
            throw ApiException.of(ErrorCode.IDEMPOTENCY_KEY_REUSED)
                    .field(FieldErrors.conflict(FieldErrors.headerPath(IdempotencyKey.HEADER_NAME),
                            "幂等键已存在但请求摘要不同"));
        }

        Integer code = record.getResponseCode();
        if (code == null || code == IdempotencyRecord.PLACEHOLDER_RESPONSE_CODE) {
            throw new IllegalStateException(
                    "读到未完成的幂等记录（response_code=" + code + "）：占位行不该被提交出去，这是 bug");
        }

        JsonNode stored = objectMapper.readTree(record.getResponseJson());
        JsonNode data = stored.get("data");
        JsonNode originalRequestIdNode = stored.path("requestId");
        String originalRequestId = originalRequestIdNode.isString() ? originalRequestIdNode.stringValue() : null;

        log.info("幂等重放 operation={} actorId={} 原 requestId={}",
                spec.operationId(), record.getActorId(), originalRequestId);
        return new CommandResult(code, record.getResponseLocation(), data, true, originalRequestId);
    }

    // ------------------------------------------------------------------ 工具

    /** 存档信封：{@code {requestId, data}}，保留原 requestId 供重放头使用。 */
    private String envelope(String requestId, JsonNode data) {
        return objectMapper.writeValueAsString(new ApiResponse<>(requestId, data));
    }

    /** 取当前身份：只认已校验令牌的 sub。 */
    private static long currentActorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof Jwt jwt)) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }

    private static final class IdempotencyCollision extends RuntimeException {
        IdempotencyCollision(Throwable cause) {
            super("幂等键已被并发请求占用", cause);
        }
    }
}
