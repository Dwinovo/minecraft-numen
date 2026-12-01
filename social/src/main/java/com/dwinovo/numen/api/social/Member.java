package com.dwinovo.numen.api.social;

/**
 * 聊天里的一个成员。读到哪(readSeq)就记在这一行上:已读只有这一处。
 *
 * @param joinedAt  进来的时刻
 * @param joinedSeq 进来时聊天的最后一个编号(群里就是她那条"进群"事件的编号,各成员互不相同,所以也是先后顺序)
 * @param readSeq   已读到第几条;新成员从进来时的最后一个编号起
 */
public record Member(Party party, long joinedAt, long joinedSeq, long readSeq) {
}
