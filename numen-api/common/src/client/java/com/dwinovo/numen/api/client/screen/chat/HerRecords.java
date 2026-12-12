package com.dwinovo.numen.api.client.screen.chat;

import com.dwinovo.numen.api.client.agent.ClientCompanions;
import com.dwinovo.numen.api.client.agent.ClientLibraries;
import com.dwinovo.numen.api.client.ui.part.ProfilePane;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.mind.LibraryDesk;
import com.dwinovo.numen.api.task.Schedule;
import net.minecraft.client.resources.language.I18n;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 资料面板上她留下来的东西那几组:记忆(她记下的每一条,连同整份的导出与清空)、定时(到点对她说的话)、删掉她。
 * 这里只把表翻译成行、把点了哪一行交给 {@link HerActions};两张表是服务端那一份的镜像,面板对着她时隔几秒要一次最新的。
 */
final class HerRecords {

    /** 记忆那一组平常露出最新的几条,其余收着。 */
    private static final int NOTES_SHOWN = 3;
    private static final long REFRESH_MS = 5_000L;
    private static final String NOTE = "note:", NOTE_NEW = "note-new", NOTES_ALL = "notes-all",
            SCHEDULE = "schedule:", SCHEDULE_NEW = "schedule-new",
            EXPORT = "memory-export", WIPE = "memory-wipe", DISMISS = "dismiss";

    private final HerActions actions;
    /** 记忆那一组整个展开着的是谁的;没有展开的是 null。 */
    private UUID unfolded;
    private long askedMs;

    HerRecords(HerActions actions) {
        this.actions = actions;
    }

    /** 面板对着她的每一帧:到时候了就向服务端要一次两张表。 */
    void refresh(long nowMs) {
        if (nowMs - askedMs <= REFRESH_MS) return;
        askedMs = nowMs;
        ClientCompanions.library().ask(LibraryDesk.NOTES);
        ClientCompanions.library().ask(LibraryDesk.SCHEDULES);
    }

    /** 把她的记忆那一组整个展开。 */
    void unfold(UUID her) {
        unfolded = her;
    }

    /**
     * 记忆:一条一行(它的一句说明,下面是哪天记的、哪一类),新的在前;多过 {@link #NOTES_SHOWN} 条时其余的收在"全部"那一行下面,
     * 点它展开或收起;然后是新写一条、整份导出、整份清空;组下面写着记忆存在哪。
     */
    ProfilePane.Group memory(UUID her) {
        List<ClientLibraries.Note> notes = ClientLibraries.notes(her);
        boolean all = her.equals(unfolded);
        List<ProfilePane.Item> items = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            ClientLibraries.Note note = notes.get(i);
            if (i == NOTES_SHOWN) {
                items.add(ProfilePane.Item.icon(NOTES_ALL, "down", I18n.get(Keys.PANE_NOTES_ALL), null, ProfilePane.Tone.NORMAL)
                        .withBadge(String.valueOf(notes.size())));
            }
            items.add(ProfilePane.Item.icon(NOTE + note.name(), "book", note.description(),
                    I18n.get(Keys.PANE_NOTE_META, note.day(), I18n.get(Keys.NOTE_TYPE + "." + note.type())), ProfilePane.Tone.NORMAL)
                    .withFolded(i >= NOTES_SHOWN && !all));
        }
        items.add(ProfilePane.Item.icon(NOTE_NEW, "plus", I18n.get(Keys.NOTE_ADD), null, ProfilePane.Tone.ADD));
        items.add(ProfilePane.Item.icon(EXPORT, "copy", I18n.get(Keys.PROFILE_EXPORT), null, ProfilePane.Tone.NORMAL));
        items.add(ProfilePane.Item.icon(WIPE, "brush", I18n.get(Keys.PROFILE_WIPE), null, ProfilePane.Tone.DANGER));
        return new ProfilePane.Group(I18n.get(Keys.PROFILE_MEMORY), items, I18n.get(Keys.PROFILE_MEMORY_HERE));
    }

    /** 定时:一条一行(那句话,下面是每隔多久),最后一行是新定一条;一条也没有时下面写着定时是什么。 */
    ProfilePane.Group schedules(UUID her) {
        List<ClientLibraries.Schedule> timed = ClientLibraries.schedules(her);
        List<ProfilePane.Item> items = new ArrayList<>();
        for (ClientLibraries.Schedule one : timed) {
            items.add(ProfilePane.Item.icon(SCHEDULE + one.id(), "clock", one.text(), every(one.every()), ProfilePane.Tone.NORMAL));
        }
        items.add(ProfilePane.Item.icon(SCHEDULE_NEW, "plus", I18n.get(Keys.SCHEDULE_ADD), null, ProfilePane.Tone.ADD));
        return new ProfilePane.Group(I18n.get(Keys.SCHEDULE_SECTION), items, timed.isEmpty() ? I18n.get(Keys.SCHEDULE_NONE) : null);
    }

    /** 面板最底下:删掉她。 */
    ProfilePane.Group farewell() {
        return new ProfilePane.Group(null, List.of(
                ProfilePane.Item.icon(DISMISS, "trash", I18n.get(Keys.PANE_DISMISS), null, ProfilePane.Tone.DANGER)), null);
    }

    /** 点了面板上的一行:是这几组里的就办掉并返回 true。 */
    boolean click(UUID her, String id) {
        if (id.equals(NOTES_ALL)) unfolded = her.equals(unfolded) ? null : her;
        else if (id.equals(NOTE_NEW)) actions.note(her, null);
        else if (id.startsWith(NOTE)) actions.note(her, id.substring(NOTE.length()));
        else if (id.equals(SCHEDULE_NEW)) actions.schedule(her, null);
        else if (id.startsWith(SCHEDULE)) actions.schedule(her, id.substring(SCHEDULE.length()));
        else if (id.equals(EXPORT)) actions.exportMemory(her);
        else if (id.equals(WIPE)) actions.wipe(her);
        else if (id.equals(DISMISS)) actions.dismiss(her);
        else return false;
        return true;
    }

    /** 间隔用玩家看得懂的单位写:整日的按游戏日,否则按游戏小时(1000 刻)。 */
    private static String every(long ticks) {
        return ticks % Schedule.DAY_TICKS == 0 ? I18n.get(Keys.SCHEDULE_EVERY_DAYS, ticks / Schedule.DAY_TICKS)
                : I18n.get(Keys.SCHEDULE_EVERY_HOURS, Math.max(1, Math.round(ticks / 1000f)));
    }
}
