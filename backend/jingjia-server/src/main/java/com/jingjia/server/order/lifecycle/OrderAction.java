package com.jingjia.server.order.lifecycle;

import com.jingjia.common.identity.Role;

import java.util.Set;

/** 订单生命周期基础动作表（规格 §4.5.2 / §6.6.4）。 */
public enum OrderAction {
    ACCEPT("acceptOrder", "accept", "ACCEPT_ORDER", Role.CLEANER, Set.of("RESERVED"), "ACCEPTED"),
    DECLINE("declineOrder", "decline", "DECLINE_ORDER", Role.CLEANER, Set.of("RESERVED"), "CANCELLED"),
    CANCEL("cancelOrder", "cancel", "CANCEL_ORDER", Role.EMPLOYER, Set.of("RESERVED", "ACCEPTED"), "CANCELLED"),
    DEPART("departOrder", "depart", "DEPART_ORDER", Role.CLEANER, Set.of("ACCEPTED"), "EN_ROUTE"),
    ARRIVE("arriveOrder", "arrive", "ARRIVE_ORDER", Role.CLEANER, Set.of("EN_ROUTE"), "ARRIVED"),
    CLOSE("closeOrder", "close", "CLOSE_ORDER", Role.EMPLOYER, Set.of("COMPLETED"), "CLOSED");

    private final String operationId;
    private final String pathSegment;
    private final String logAction;
    private final Role role;
    private final Set<String> fromStates;
    private final String toState;

    OrderAction(String operationId, String pathSegment, String logAction, Role role,
                Set<String> fromStates, String toState) {
        this.operationId = operationId;
        this.pathSegment = pathSegment;
        this.logAction = logAction;
        this.role = role;
        this.fromStates = fromStates;
        this.toState = toState;
    }

    public String operationId() {
        return operationId;
    }

    public String pathSegment() {
        return pathSegment;
    }

    public String logAction() {
        return logAction;
    }

    public Role role() {
        return role;
    }

    public Set<String> fromStates() {
        return fromStates;
    }

    public String toState() {
        return toState;
    }

    public boolean clearsReservation() {
        return "CANCELLED".equals(toState);
    }
}
