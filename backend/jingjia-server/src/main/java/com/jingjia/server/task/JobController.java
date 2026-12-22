package com.jingjia.server.task;

import com.jingjia.common.error.ApiException;
import com.jingjia.common.error.ErrorCode;
import com.jingjia.common.error.FieldErrors;
import com.jingjia.server.web.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 任务发起人或 ADMIN 可读（规格 §6.10.3）；不接受查询参数。 */
@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final JobQueryService service;

    public JobController(JobQueryService service) {
        this.service = service;
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<ApiResponse<JobView>> get(
            @AuthenticationPrincipal Jwt jwt,
            @PathVariable("jobId") String jobId,
            @RequestParam MultiValueMap<String, String> query,
            HttpServletRequest request) {
        for (var entry : query.entrySet()) {
            throw ApiException.invalid(FieldErrors.notAllowed(
                    "/" + entry.getKey(), "本接口不接受查询参数或重复参数"));
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(ApiResponse.of(request, service.get(actorId(jwt),
                        JobInputs.id(jobId, "jobId"))));
    }

    private static long actorId(Jwt jwt) {
        try {
            return Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw ApiException.of(ErrorCode.UNAUTHENTICATED);
        }
    }
}
