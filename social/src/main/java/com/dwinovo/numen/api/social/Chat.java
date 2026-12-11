package com.dwinovo.numen.api.social;

/**
 * 一段聊天:两个形状。{@link Shape#DIRECT} 是两方的,它存在就是"这两方是联系人",只有 {@code id}(其余都空);
 * {@link Shape#GROUP} 是多方的,多出名字、群主(一个人的编号)与两项设置。
 *
 * @param name     群名;两方的为 null
 * @param owner    群主;两方的为 null
 * @param responder 不点名时谁回;两方的为 null
 * @param approval 入群要不要群主审批;两方的为 false
 * @param lastSeq  最后一条消息的编号,没有消息是 0(由消息表算出,不另存)
 */
public record Chat(String id, Shape shape, String name, String owner, Responder responder, boolean approval, long lastSeq) {

    public enum Shape {
        DIRECT,
        GROUP
    }
}
