package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.identity.Role;
import com.jingjia.server.user.UserEntity;
import com.jingjia.server.user.UserMapper;
import com.jingjia.server.web.UtcTimes;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

@Service
public class JobQueryService {

    private final JobMapper mapper;
    private final UserMapper users;
    private final List<JobResultResolver> resolvers;

    public JobQueryService(JobMapper mapper, UserMapper users,
                           @Nullable List<JobResultResolver> resolvers) {
        this.mapper = mapper;
        this.users = users;
        this.resolvers = resolvers == null ? List.of() : List.copyOf(resolvers);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public JobView get(long actorId, long jobId) {
        UserEntity user = users.findById(actorId);
        if (user == null || !user.isEnabled()) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
        JobRow row = mapper.find(jobId);
        if (row == null) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }
        if (user.getRole() != Role.ADMIN && !Objects.equals(row.actorId, actorId)) {
            throw ApiException.of(ErrorCode.RESOURCE_NOT_FOUND);
        }

        Object result = null;
        boolean resultStale = false;
        String staleReason = null;
        JobResultResolver resolver = resolvers.stream()
                .filter(r -> r.supports(row.type))
                .findFirst()
                .orElse(null);
        if (resolver != null) {
            JobResultResolver.Result resolved = resolver.resolve(row);
            result = resolved.result();
            resultStale = resolved.resultStale();
            staleReason = resolved.staleReason();
        }

        JobErrorView error = row.lastErrorCode == null ? null : new JobErrorView(
                row.lastErrorCode,
                row.lastErrorMessage == null ? "" : row.lastErrorMessage,
                Boolean.TRUE.equals(row.lastErrorRetryable));
        return new JobView(
                String.valueOf(row.id),
                row.type,
                row.status,
                UtcTimes.format(row.createdAt),
                UtcTimes.format(row.updatedAt),
                row.attempts,
                row.retryGeneration,
                UtcTimes.format(row.nextRunAt),
                error,
                result,
                resultStale,
                staleReason);
    }
}
