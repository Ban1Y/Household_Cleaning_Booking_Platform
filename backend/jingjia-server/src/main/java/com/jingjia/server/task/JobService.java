package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

@Service
public class JobService {

    private static final Set<String> TYPES = Set.of("QUOTE_ANALYSIS", "KNOWLEDGE_INDEX");
    private static final int MAX_ATTEMPTS = 100;
    private static final int MAX_RETRY_GENERATION = 3;

    private final JobMapper mapper;
    private final JobAuthorization authorization;
    private final TaskProperties properties;
    private final TransactionTemplate tx;

    public JobService(JobMapper mapper, JobAuthorization authorization,
                      TaskProperties properties, PlatformTransactionManager manager) {
        this.mapper = mapper;
        this.authorization = authorization;
        this.properties = properties;
        this.tx = new TransactionTemplate(manager);
        this.tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    /**
     * 业务事务内入队；同 businessKey 已存在则复用并返回已有任务 ID。
     */
    public long enqueue(String type, String businessKey, long actorId,
                        String resourceId, String payload) {
        if (!TYPES.contains(type) || businessKey == null || businessKey.isBlank()
                || businessKey.length() > 255 || actorId < 1 || payload == null
                || payload.length() > 16000
                || (resourceId != null && resourceId.length() > 64)) {
            throw new IllegalArgumentException("Invalid job identity");
        }
        Long id = tx.execute(status -> {
            JobRow existing = mapper.findByBusinessKey(businessKey);
            if (existing != null) {
                return existing.id;
            }
            JobRow row = new JobRow();
            row.type = type;
            row.businessKey = businessKey;
            row.actorId = actorId;
            row.resourceId = resourceId;
            row.payload = payload;
            try {
                mapper.insert(row);
            } catch (DuplicateKeyException e) {
                JobRow winner = mapper.findByBusinessKey(businessKey);
                if (winner != null) {
                    return winner.id;
                }
                throw e;
            }
            return row.id;
        });
        if (id == null) {
            throw ApiException.internal();
        }
        return id;
    }

    public JobLease claim(String type, String worker) {
        if (!TYPES.contains(type) || worker == null
                || !worker.matches("[A-Za-z0-9_.-]{1,64}")) {
            throw new IllegalArgumentException("Invalid worker/type");
        }
        return tx.execute(status -> {
            mapper.exhaust(type);
            JobRow row = mapper.candidate(type);
            if (row == null) {
                return null;
            }
            String token = UUID.randomUUID().toString();
            if (mapper.claim(row.id, token, worker,
                    properties.lease().toNanos() / 1000) != 1) {
                throw ApiException.internal();
            }
            return new JobLease(row.id, token);
        });
    }

    public boolean renew(JobLease lease) {
        Boolean renewed = tx.execute(status -> {
            try {
                valid(lease);
            } catch (StaleLeaseException e) {
                return false;
            }
            return mapper.renew(lease.jobId(), lease.claimToken(),
                    properties.lease().toNanos() / 1000) == 1;
        });
        return Boolean.TRUE.equals(renewed);
    }

    public JobRow beforeExecution(JobLease lease) {
        return tx.execute(status -> {
            JobRow row = valid(lease);
            authorization.require(row);
            return row;
        });
    }

    /** 回调只做数据库结果写入，不能在此调用模型、文件解析或向量网络。 */
    public boolean complete(JobLease lease, Consumer<JobRow> saveResult) {
        Boolean done = tx.execute(status -> {
            JobRow row = valid(lease);
            authorization.require(row);
            saveResult.accept(row);
            if (mapper.succeed(row.id, lease.claimToken()) != 1) {
                throw new StaleLeaseException();
            }
            return true;
        });
        return Boolean.TRUE.equals(done);
    }

    public boolean fail(JobLease lease, ErrorCode code, boolean retryable) {
        return failWith(lease, code, retryable, row -> {
        });
    }

    public boolean failWith(JobLease lease, ErrorCode code, boolean retryable,
                            Consumer<JobRow> saveFailure) {
        return failWithCode(lease, code.name(), code.defaultMessage(), retryable, saveFailure);
    }

    /** 允许 Handler 写入非 ErrorCode 枚举内的任务错误码（如 VALIDATION_FAILED）。 */
    public boolean failWithCode(JobLease lease, String code, String message, boolean retryable,
                                Consumer<JobRow> saveFailure) {
        Boolean failed = tx.execute(status -> {
            JobRow row;
            try {
                row = valid(lease);
            } catch (StaleLeaseException e) {
                return false;
            }
            saveFailure.accept(row);
            boolean retry = retryable
                    && row.attempts < MAX_ATTEMPTS
                    && row.retryGeneration <= MAX_RETRY_GENERATION;
            long delay = retry ? retryDelaySeconds(row.attempts) : 0L;
            String errorMessage = message == null ? "" : message;
            if (errorMessage.length() > 500) {
                errorMessage = errorMessage.substring(0, 500);
            }
            if (mapper.fail(row.id, lease.claimToken(),
                    retry ? "RETRY_WAIT" : "FAILED", delay,
                    code, errorMessage, retryable) != 1) {
                throw new StaleLeaseException();
            }
            return true;
        });
        return Boolean.TRUE.equals(failed);
    }

    private static long retryDelaySeconds(int attempts) {
        if (attempts >= 30) {
            return 1_073_741_824L;
        }
        return 1L << attempts;
    }

    private JobRow valid(JobLease lease) {
        JobRow row = mapper.lock(lease.jobId());
        if (row == null
                || !"RUNNING".equals(row.status)
                || !Objects.equals(row.claimToken, lease.claimToken())
                || row.leaseUntil == null
                || !row.leaseUntil.isAfter(mapper.now())) {
            throw new StaleLeaseException();
        }
        return row;
    }

    public static class StaleLeaseException extends RuntimeException {
    }
}
