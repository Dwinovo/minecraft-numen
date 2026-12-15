package com.dwinovo.numen.plugins.tlm;

/**
 * {@code tlm} 的说明(Markdown):车万女仆(Touhou Little Maid)联动,她经 {@code ApiSearch} 读到的第一份。函数各自的签名与说明由登记生成,
 * 这里讲它们之外的:这个插件干什么、函数怎么配合。
 */
final class TlmGuide {

    private TlmGuide() {}

    static final String TEXT = """
            # tlm

            Touhou Little Maid (TLM) adds maids: companions that a player tames, equips and sets to work. This plugin lets you raise maids the way your owner does, and wear a maid model yourself.

            ## How the functions fit
            - `tlm.maid` is the keeping of maids. `tlm.maids()` shows the maids that are yours (nearby, in unloaded chunks, and tombstones) with the ids every other function takes; `tlm.maid(id)` shows one maid in full, with whether each work mode can be switched to right now and what it is missing. The rest changes her: `tlm.maid_task` (work mode), `tlm.maid_config` (home, pickup, schedule and the config page), `tlm.maid_targets` and `tlm.set_maid_targets` (whom she attacks), `tlm.name_maid`, `tlm.maid_model` and `tlm.set_maid_model`, and `tlm.give_maid` and `tlm.take_from_maid` to hand items over and back. These act within about 7 blocks of her, so stand beside her first.
            - Your own look: `tlm.models()` shows the installed maid models, `tlm.wear_model(model)` puts one on you and `tlm.take_off_model()` takes it off. It covers your whole body, so a YSM model stops showing until you remove it; it does not ask your owner.
            - `tlm.altar_recipes()` lists what the altar can craft, with its power points.

            ## Things to know
            - A wild maid is tamed with a cake (`minecraft.use_entity` on her, with the cake), after which a `maid_tamed` event tells you she is yours. A maid's id comes from `minecraft.entities` or `tlm.maids`, and changes after a server restart.
            - Your power points and how many maids TLM counts as yours are in your `<state>` every turn (`tlm_power`, `tlm_maids`).
            - While you wear a maid model, `tlm_model` (with its name and what its author says) is in `<state>`. You may let a little of that character into how you talk and act, but you are still yourself: do not swap your whole persona for it.

            ## Example
            ```lua
            local maid = tlm.maids().here[1]
            tlm.maid_task("touhou_little_maid:farm", {maid = maid.id})
            ```
            """;
}
