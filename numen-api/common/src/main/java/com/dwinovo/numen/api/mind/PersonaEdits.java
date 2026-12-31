package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Shelf;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Atomic;
import com.dwinovo.numen.api.store.StoreException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/** 在客户端主线程提交一次人设编辑。客户端的库、偏好和同伴共用同一条写车道。 */
final class PersonaEdits {
    private PersonaEdits() {}

    static void save(Path client, LibraryDesk.Sources sources, EntryId from, EntryId to,
                     String text, String original) throws IOException {
        Shelf shelf = sources.library(PersonaLibrary.KIND).shelf();
        if (from == null) {
            shelf.createFile(to, text.getBytes(StandardCharsets.UTF_8));
            return;
        }
        synchronized (shelf) {
            shelf.settled().join();
            shelf.checkDirectory();
            Shelf.Item item = shelf.get(from);
            if (item == null || original != null && !original.equals(item.text()))
                throw new IOException("stale persona: " + from);
            checkUnchanged(item.path(), item.text());
            if (from.equals(to)) {
                if (!text.equals(item.text())) {
                    Atomic.write(item.path(), text);
                    shelf.reload();
                }
                return;
            }

            // 两份文件都在时才移动引用。中断时引用仍有对应文件,失败时只撤销自己写的内容。
            synchronized (sources.prefs()) {
                var refs = EntryReferences.plan(client, PersonaLibrary.KIND, from.toString(), to.toString(),
                        EntryReferences.Operation.RENAME);
                shelf.createFile(to, text.getBytes(StandardCharsets.UTF_8));
                try {
                    refs.apply();
                    checkUnchanged(item.path(), item.text());
                    Files.delete(item.path());
                } catch (IOException | StoreException failed) {
                    try {
                        refs.rollback();
                        Path target = shelf.pathOf(to);
                        checkUnchanged(target, text);
                        Files.delete(target);
                    } catch (IOException | StoreException undo) {
                        failed.addSuppressed(undo);
                    }
                    throw failed;
                } finally {
                    shelf.reload();
                }
                sources.prefs().moved(PersonaLibrary.KIND.dir(), from, to);
                for (LoopHost brain : sources.brains()) brain.personaMoved(from, to);
            }
        }
    }

    private static void checkUnchanged(Path file, String text) throws IOException {
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Files.readString(file).equals(text))
            throw new IOException("file changed outside the library: " + file);
    }
}
