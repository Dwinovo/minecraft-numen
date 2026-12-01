package com.dwinovo.numen.api.contact;

/**
 * 一次联系人工具调用的答复,服务端写成给她读的英文:成功的结果,或被拒绝的原因加她接下来能做什么。大脑原样交给模型,不改写。
 *
 * @param refused 是拒绝而不是结果
 */
public record Reply(String text, boolean refused) {
}
