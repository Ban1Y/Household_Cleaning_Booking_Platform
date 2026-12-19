package com.jingjia.server.order.fulfillment;

import com.jingjia.server.web.InputValues;
import tools.jackson.databind.JsonNode;

import java.time.LocalDateTime;
import java.util.Set;

/** start / complete 请求体严格校验（规格 §6.6.4）。 */
final class FulfillmentInputs {

    private FulfillmentInputs() {
    }

    record Start(int version) {
    }

    record Completion(int version, LocalDateTime actualFinish, String serviceResult) {
    }

    static Start start(JsonNode body) {
        InputValues.object(body, Set.of("expectedRowVersion"));
        return new Start(InputValues.version(body, "expectedRowVersion"));
    }

    static Completion completion(JsonNode body) {
        InputValues.object(body, Set.of("expectedRowVersion", "actualFinish", "serviceResult"));
        int version = InputValues.version(body, "expectedRowVersion");
        LocalDateTime actualFinish = InputValues.time(body, "actualFinish");
        String serviceResult = InputValues.boundedText(body, "serviceResult", 2000);
        return new Completion(version, actualFinish, serviceResult);
    }
}
