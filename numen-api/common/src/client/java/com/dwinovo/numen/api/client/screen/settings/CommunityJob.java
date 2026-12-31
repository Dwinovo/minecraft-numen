package com.dwinovo.numen.api.client.screen.settings;

import com.dwinovo.numen.api.client.community.CommunityFailure;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** 一处异步交互只接收最近一次请求的答复。页面状态只在游戏线程上改。 */
final class CommunityJob {
    private Thread pending;
    private CommunityFailure failure;

    boolean busy() { return pending != null; }
    boolean failed() { return failure != null; }
    Path conflict() { return failure == null ? null : failure.conflict; }

    void run(Runnable work) {
        run(() -> { work.run(); return null; }, ignored -> {});
    }

    <T> void run(Supplier<T> work, Consumer<T> done) {
        cancel();
        pending = Thread.ofVirtual().name("Numen community").start(() -> {
            Thread worker = Thread.currentThread();
            try {
                T result = work.get();
                finish(worker, () -> done.accept(result));
            } catch (CommunityFailure problem) {
                finish(worker, () -> failure = problem);
            } catch (RuntimeException unexpected) {
                com.dwinovo.numen.api.Constants.LOG.warn("[numen-community] Request failed: {}", unexpected.getClass().getName());
                finish(worker, () -> failure = new CommunityFailure(CommunityFailure.Reason.INVALID));
            }
        });
    }

    private void finish(Thread worker, Runnable update) {
        Minecraft.getInstance().execute(() -> {
            if (pending != worker) return;
            pending = null;
            update.run();
        });
    }

    void cancel() {
        failure = null;
        if (pending != null) pending.interrupt();
        pending = null;
    }

    String message() {
        if (failure == null) return "";
        String key = switch (failure.reason) {
            case INVALID -> Keys.COMMUNITY_INVALID;
            case LOGIN -> Keys.COMMUNITY_LOGIN;
            case DENIED -> Keys.COMMUNITY_DENIED;
            case SCOPE -> Keys.COMMUNITY_SCOPE;
            case RESTRICTED -> Keys.COMMUNITY_RESTRICTED;
            case UNAVAILABLE -> Keys.COMMUNITY_UNAVAILABLE;
            case LIMIT -> Keys.COMMUNITY_LIMIT;
            case OFFLINE -> Keys.COMMUNITY_OFFLINE;
            case PACKAGE -> Keys.COMMUNITY_PACKAGE;
            case CONFLICT -> Keys.LIBRARY_CONFLICT;
            case COMMAND -> Keys.COMMUNITY_COMMAND;
            case DISK -> Keys.LIBRARY_DISK;
            case STORAGE -> Keys.COMMUNITY_STORAGE;
        };
        return I18n.get(key, failure.detail);
    }
}
