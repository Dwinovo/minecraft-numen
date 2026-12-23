package com.dwinovo.numen.plugins.polymorph;

/** {@code polymorph} 的说明(Markdown):她经 {@code ApiSearch} 读到的第一份。这个插件没有自己的函数。 */
final class PolymorphGuide {

    private PolymorphGuide() {}

    static final String TEXT = """
            # polymorph

            Polymorph lets a player choose the result when several recipes take the same ingredients. This plugin adds no functions of its own: it makes that choice for you when you craft.

            ## What changes
            - `minecraft.craft(id)` makes exactly the recipe you name, also when another recipe takes the same ingredients. `minecraft.recipes(item)` gives the ids.

            ## Example
            ```lua
            minecraft.craft("some_mod:bronze_gear", {count = 4})
            ```
            """;
}
