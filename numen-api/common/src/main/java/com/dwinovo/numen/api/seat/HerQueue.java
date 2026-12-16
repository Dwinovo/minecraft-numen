package com.dwinovo.numen.api.seat;

import com.dwinovo.numen.api.agent.inbox.EventQueue;
import com.dwinovo.numen.api.agent.inbox.EventTypes;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.db.Reads;
import com.dwinovo.numen.api.db.Tx;
import com.dwinovo.numen.api.records.QueueBook;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 等她处理的事在数据库里的样子({@link QueueBook}):一条一行,类型是条目的类型,正文是 {@link SeatEvent#toBody}。队列只有这一个,
 * 服务端发出的事与她的大脑交来的话都存在这里,不论她的座位上有没有人;条目由大脑消化进记录时一起离开({@link #consume})。
 * 每个操作接数据库给的句柄,不开事务。
 *
 * <p>同伴在表里是她的 UUID 的文本。
 */
final class HerQueue {

    /**
     * 存下一件事的结果。
     *
     * @param stored  存进去的事件,带着编号,按存的先后(挤满了的话,最后一条是记着丢了几条的那一条)
     * @param evicted 为它挤出去的条目的编号
     */
    record Pushed(List<SeatEvent> stored, List<Long> evicted) {}

    private HerQueue() {}

    /**
     * 把一件事存进她的队列。队列满了({@link EventQueue#DEFAULT_CAP})按 {@link EventQueue#evictee} 挤:丢的条数记在队里那一条
     * {@link EventTypes#DROPPED} 上(换一条新的,条数加上),它不在被挤的候选里。
     */
    static Pushed push(Tx tx, UUID companion, SeatEvent event) {
        String who = companion.toString();
        SeatEvent effective = event.effective();
        long seq = QueueBook.push(tx, who, effective.type(), effective.toBody().toString());
        List<SeatEvent> stored = new ArrayList<>(List.of(effective.withSeq(seq)));
        List<Long> evicted = new ArrayList<>();
        if (QueueBook.count(tx, who) > EventQueue.DEFAULT_CAP) {
            trim(tx, companion, effective, stored, evicted);
        }
        return new Pushed(List.copyOf(stored), List.copyOf(evicted));
    }

    private static void trim(Tx tx, UUID companion, SeatEvent last, List<SeatEvent> stored, List<Long> evicted) {
        String who = companion.toString();
        List<SeatEvent> all = snapshot(tx, companion);
        SeatEvent note = all.stream().filter(e -> EventTypes.DROPPED.equals(e.type())).findFirst().orElse(null);
        List<SeatEvent> others = new ArrayList<>(all);
        others.remove(note);
        int dropped = 0;
        // 记着丢了几条的那一条也占一个位置:丢到只剩上限减一条,再放它
        while (others.size() > EventQueue.DEFAULT_CAP - 1) {
            SeatEvent gone = others.remove(EventQueue.evictee(others.stream().map(SeatEvent::entry).toList()));
            evicted.add(gone.seq());
            dropped++;
        }
        QueueBook.remove(tx, who, evicted);
        stored.removeIf(e -> evicted.contains(e.seq()));
        if (note != null) {
            QueueBook.remove(tx, who, List.of(note.seq()));
            evicted.add(note.seq());
        }
        int total = (note == null ? 0 : EventQueue.droppedCount(note.text())) + dropped;
        EventQueue.Entry entry = new EventQueue.Entry(EventTypes.DROPPED, EventQueue.droppedNote(total, last.dayTime()),
                last.entry().ts(), false);
        SeatEvent fresh = SeatEvent.of(companion, last.generation(), entry, last.gameTime(), last.dayTime()).effective();
        long seq = QueueBook.push(tx, who, fresh.type(), fresh.toBody().toString());
        stored.add(fresh.withSeq(seq));
    }

    /** 她队列里的全部事件,按编号。 */
    static List<SeatEvent> snapshot(Reads reads, UUID companion) {
        return QueueBook.all(reads, companion.toString()).stream()
                .map(row -> SeatEvent.fromBody(companion, row.seq(), JsonParser.parseString(row.body()).getAsJsonObject()))
                .toList();
    }

    /** 队列里还没处理的条目带着的图的编号:这些图她还要用,不能删。 */
    static Set<String> pictureIds(Reads reads, UUID companion) {
        return snapshot(reads, companion).stream().flatMap(event -> event.entry().pictures().stream())
                .map(PictureRef::id).collect(Collectors.toSet());
    }

    /** 队列里这些编号的条目,按给的顺序;不在队列里的编号被忽略。 */
    static List<SeatEvent> entries(Reads reads, UUID companion, Collection<Long> seqs) {
        Map<Long, SeatEvent> queued = new HashMap<>();
        snapshot(reads, companion).forEach(event -> queued.put(event.seq(), event));
        return seqs.stream().map(queued::get).filter(Objects::nonNull).toList();
    }

    /** 这些条目被消化了,离开队列;不在队列里的编号被忽略。 */
    static void consume(Tx tx, UUID companion, Collection<Long> seqs) {
        QueueBook.remove(tx, companion.toString(), seqs);
    }
}
