package com.jingjia.server.order;

/** 订单规则快照（规格 §4.4）。创建订单时固化，后续配置变化不影响历史订单。 */
public record RulesSnapshot(
        int commuteMinutes,
        int bufferBeforeMinutes,
        int bufferAfterMinutes,
        int quoteConfirmWindowMinutes,
        int acceptWindowMinutes) {

    public static final RulesSnapshot DEFAULT = new RulesSnapshot(30, 15, 15, 10, 15);

    public static RulesSnapshot forCommute(int commuteMinutes) {
        return new RulesSnapshot(commuteMinutes,
                DEFAULT.bufferBeforeMinutes(),
                DEFAULT.bufferAfterMinutes(),
                DEFAULT.quoteConfirmWindowMinutes(),
                DEFAULT.acceptWindowMinutes());
    }
}
