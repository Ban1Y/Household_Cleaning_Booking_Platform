package com.jingjia.server.command;

import tools.jackson.databind.JsonNode;

/**
 * 执行器的返回值：调用方（controller）照着它拼 HTTP 响应即可。
 *
 * @param httpStatus      原 HTTP 状态（重放时是当初那个）
 * @param location        原 Location，没有则 null
 * @param data            响应数据
 * @param replayed        是不是重放
 * @param originalRequestId 原请求的 requestId，只在重放时有值
 */
public record CommandResult(int httpStatus,
                            String location,
                            JsonNode data,
                            boolean replayed,
                            String originalRequestId) {
}
