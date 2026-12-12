package com.dwinovo.numen.api.social;

/** 指向某段聊天里的某一条消息:"她这一轮是被哪条消息叫醒的"就用它说。 */
public record MessageRef(String chat, long seq) {
}
