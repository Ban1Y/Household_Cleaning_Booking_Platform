/**
 * 净家的 AI 能力模块：对业务暴露稳定接口，Spring AI 的实现藏在适配器里。
 *
 * <p>本模块不依赖 {@code jingjia-server}；业务侧的数据通过只读端口注入，避免循环依赖。
 */
package com.jingjia.ai;
