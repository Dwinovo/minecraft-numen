package com.dwinovo.numen.api.agent.request;

import com.dwinovo.numen.api.agent.loop.LoopEvent;
import com.dwinovo.numen.api.agent.memory.NoteBook;

import java.util.List;

/**
 * 注入时垫在最前的 {@code <memory>} 索引(内核的 {@code HostPort#injectionPreamble})。
 *
 * <p>索引随注入的 user 消息进历史,不放系统提示:她一 remember 它就变了,放系统提示会打碎请求前缀的 prompt cache。
 * 开局和整理后先贴完整索引,之后用上一份索引算变化。留下的是索引行,不读也不缓存正文。
 */
public final class MemoryPreamble {

    private final NoteBook notes;
    private int revisionInHistory = -1;
    private List<NoteBook.Header> previous = List.of();

    public MemoryPreamble(NoteBook notes) {
        this.notes = notes;
    }

    /** 版本没动就不取索引。改了正文但索引行相同,也不必重贴。 */
    public String next() {
        synchronized (notes) {
            int revision = notes.revision();
            if (revision == revisionInHistory) return "";
            List<NoteBook.Header> current = notes.index();
            String update = NoteBook.updateXml(previous, current);
            previous = current;
            revisionInHistory = revision;
            return update;
        }
    }

    /** 原索引可能已不在历史里,下一个增量不能再依赖它。 */
    public void on(LoopEvent event) {
        if (event instanceof LoopEvent.TranscriptBoundary) {
            synchronized (notes) {
                previous = List.of();
                revisionInHistory = -1;
            }
        }
    }
}
