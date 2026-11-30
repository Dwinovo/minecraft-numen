package com.dwinovo.numen.api.mind;

import com.dwinovo.numen.api.agent.llm.ProviderLibrary;
import com.dwinovo.numen.api.data.ModLanguageData.Keys;
import com.dwinovo.numen.api.library.LibraryKind;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.voice.VoiceProfile;

/**
 * 她身上绑定的三项库条目:模型档案、人设、声线。每一项是单选:一种库({@link #kind})里的一条,她的绑定({@code binding.json},
 * {@link Bindings})记的是条目的 id({@code 命名空间:文件名})。面板的编辑卡和召唤卡上一并选的绑定都在主人的客户端上办。
 * 皮肤不是库条目——它是文件夹里的 png,换皮肤走客户端的 {@code Wardrobe}。
 */
public enum Slot {
    PROVIDER("profile", "provider", ProviderLibrary.KIND, Keys.SETUP_PROVIDER_LABEL),
    PERSONA("persona", "persona", PersonaLibrary.KIND, Keys.SUMMON_PERSONA_LABEL),
    VOICE("voice", "voice", VoiceProfile.KIND, Keys.VOICE_SUMMON_LABEL);

    private final String command;
    private final String wire;
    private final LibraryKind kind;
    private final String label;

    Slot(String command, String wire, LibraryKind kind, String label) {
        this.command = command;
        this.wire = wire;
        this.kind = kind;
        this.label = label;
    }

    /** 界面上和给玩家的话里这一项叫什么(语言键):召唤卡、编辑卡的行标签,召唤被拒时说的是哪一项。 */
    public String label() {
        return label;
    }

    /** 命令里这一项叫什么。 */
    public String command() {
        return command;
    }

    /** 线上、绑定文件里、库协议里这一项叫什么(也是它那种库的名字)。 */
    public String wire() {
        return wire;
    }

    /** 这一项的条目住在哪一种库里。 */
    public LibraryKind kind() {
        return kind;
    }
}
