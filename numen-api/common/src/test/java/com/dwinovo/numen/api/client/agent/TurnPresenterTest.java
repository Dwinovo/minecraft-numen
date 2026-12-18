package com.dwinovo.numen.api.client.agent;

import com.dwinovo.numen.api.mind.ChatName;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** 聊天框发言者按偏好取名:人设名或同伴在名册上的注册名。 */
class TurnPresenterTest {

    private static final UUID HER = UUID.randomUUID();

    @AfterEach
    void clearRoster() {
        NumenRoster.instance().clear();
    }

    private static TurnPresenter presenter(String persona, ChatName mode) {
        NumenRoster.instance().replaceAll("world", List.of(new NumenRoster.Entry(HER, "fish")), List.of());
        return new TurnPresenter(HER, () -> null, () -> persona, () -> mode, playing -> { });
    }

    @Test
    void personaModeShowsThePersonaNameWhenThereIsOne() {
        assertEquals("DeepSeek生存模式", presenter("DeepSeek生存模式", ChatName.PERSONA).speakerName());
    }

    @Test
    void companionModeShowsTheRegisteredNameEvenWithAPersona() {
        assertEquals("fish", presenter("DeepSeek生存模式", ChatName.COMPANION).speakerName());
    }

    @Test
    void personaModeFallsBackToTheRegisteredNameWithoutAPersona() {
        assertEquals("fish", presenter(null, ChatName.PERSONA).speakerName());
        assertEquals("fish", presenter("  ", ChatName.PERSONA).speakerName());
    }
}
