package com.dwinovo.numen.api.contact;

/**
 * 一次联系人工具调用的答复,服务端写成给她读的英文:成功的结果,或被拒绝的原因加她接下来能做什么。大脑原样交给模型,不改写。
 *
 * @param refused 是拒绝而不是结果
 * @param unread  答复那一刻她有几段聊天有没读的话(队列里已经等着一条指针的不算),大脑据此换掉手里的数
 */
public record Reply(String text, boolean refused, int unread) {
}
