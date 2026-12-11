package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Roster;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.social.Party;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 队列里的指针在离开服务端去大脑的那一刻展开成她读到的聊天记录。队列里存的条目正文是空的(消息原文不抄进队列),交给大脑的两处——存下之后推出去的
 * 事件({@code events/new})与坐上座位时的队列快照({@code seat/open})——都经这一处,在那一处已经开着的事务里做,所以展开读到的和提交的是同一刻的库。
 *
 * <p>一条指针从哪一条起读:队列里在它之前、指着同一段聊天的上一条指针的消息编号;没有就是她在那段聊天里读到的地方。
 * 后一条指针因此不重复前一条已经带上的话,前一条被挤出队列时它又从读到的地方起、把那几句补上。
 */
final class Expansion {

    private Expansion() {
    }

    /** 这条事件若是指针就展开;{@code queue} 是此刻她的整个队列(含它),按编号。 */
    static SeatEvent unfold(Reads reads, Roster roster, UUID companion, List<SeatEvent> queue, SeatEvent event) {
        if (event.message() == null) {
            return event;
        }
        Long floor = null;
        for (SeatEvent earlier : queue) {
            if (earlier.seq() >= event.seq()) {
                break;
            }
            if (earlier.message() != null && earlier.message().chat().equals(event.message().chat())) {
                floor = earlier.message().seq();
            }
        }
        Contacts.Unfolded unfolded = Contacts.unfold(reads, roster, Party.companion(companion.toString()), event.message().ref(), floor);
        return event.unfold(unfolded.text(), unfolded.chatName(), unfolded.author());
    }

    /** 整个队列展开(坐上座位时)。 */
    static List<SeatEvent> unfold(Reads reads, Roster roster, UUID companion, List<SeatEvent> queue) {
        return queue.stream().map(event -> unfold(reads, roster, companion, queue, event)).toList();
    }

    /** 队列里有指针等着的聊天。 */
    static Set<String> waiting(List<SeatEvent> queue) {
        return queue.stream().filter(event -> event.message() != null).map(event -> event.message().chat())
                .collect(Collectors.toSet());
    }

    /** 她有几段聊天有没读的话,队列里已经等着一条指针的不算。 */
    static int unreadChats(Reads reads, UUID companion, List<SeatEvent> queue) {
        return Contacts.unreadChats(reads, Party.companion(companion.toString()), waiting(queue));
    }
}
