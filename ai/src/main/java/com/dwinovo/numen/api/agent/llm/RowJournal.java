package com.dwinovo.numen.api.agent.llm;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * {@link ConvoState} 的账写成对话记录的行({@link Rows}):每条消息、状态、整理边界换成行,按顺序交给 {@link Sink}。
 * 行往哪儿去(座位上的追加、测试里的一张表)是 Sink 的事,这里不认识。
 *
 * <p>{@link #begin} 到 {@link #end} 之间写的行攒着,{@code end} 时连同它们消化掉的队列条目的编号一次交给 Sink:行与条目一起进、一起不进。
 * 其间换了新会话({@link #cleared})的话,先把攒着的行交出去再换,条目的编号随先到的那一次交。
 *
 * <p>线程:同 {@link ConvoState},一个线程。
 */
public final class RowJournal implements ConvoState.Journal {

    /** 写下的行去哪儿。 */
    public interface Sink {

        /** 新写的行,按写的顺序;{@code consumed} 是随它们一起消化掉的队列条目的编号(可以是空)。 */
        void rows(List<JsonObject> rows, List<Long> consumed);

        /** 对话接着在一个新的会话里写:此后的行属于它,旧的一份留在原处;{@code consumed} 同上。 */
        void newConversation(List<Long> consumed);

        /** 这几条队列条目没有伴随任何行就离开了队列。 */
        void consumed(List<Long> seqs);
    }

    private final Rows.Writer writer;
    private final Function<ConvoState.Msg, Rows.Stamp> stamp;
    private final Sink sink;
    /** {@link #begin} 到 {@link #end} 之间:要消化的条目;不在其间是 {@code null}。 */
    private List<Long> consuming;
    /** 其间攒着、还没交的行。 */
    private final List<JsonObject> held = new ArrayList<>();
    /** 其间要消化的条目已经随一次交给 Sink 的话交出去了。 */
    private boolean handed;

    /**
     * @param stamp 一条消息的 {@code conv};状态与边界行盖 {@code stamp.apply(null)}
     */
    public RowJournal(Rows.Writer writer, Function<ConvoState.Msg, Rows.Stamp> stamp, Sink sink) {
        this.writer = writer;
        this.stamp = stamp;
        this.sink = sink;
    }

    @Override
    public void append(ConvoState.Msg msg) {
        write(writer.write(msg, stamp.apply(msg)));
    }

    @Override
    public void attach(String type, JsonObject fields) {
        write(List.of(writer.attach(type, fields, stamp.apply(null))));
    }

    @Override
    public void compacted(String summary, int keptTail, JsonObject meta) {
        write(writer.compact(summary, keptTail, meta, stamp.apply(null)));
    }

    @Override
    public void cleared() {
        flush();
        writer.restart();
        sink.newConversation(take());
    }

    @Override
    public void begin(List<Long> consumed) {
        consuming = List.copyOf(consumed);
        handed = false;
    }

    @Override
    public void end() {
        flush();
        List<Long> left = take();
        if (!left.isEmpty()) {
            sink.consumed(left);
        }
        consuming = null;
    }

    @Override
    public void consumed(List<Long> seqs) {
        sink.consumed(seqs);
    }

    private void write(List<JsonObject> rows) {
        if (consuming == null) {
            sink.rows(rows, List.of());
        } else {
            held.addAll(rows);
        }
    }

    private void flush() {
        if (!held.isEmpty()) {
            sink.rows(List.copyOf(held), take());
            held.clear();
        }
    }

    /** 还没交出去的要消化的条目:取一次,之后算交了。 */
    private List<Long> take() {
        if (consuming == null || handed) {
            return List.of();
        }
        handed = true;
        return consuming;
    }
}
