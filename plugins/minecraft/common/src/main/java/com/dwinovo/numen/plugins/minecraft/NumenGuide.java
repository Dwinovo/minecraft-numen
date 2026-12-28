package com.dwinovo.numen.plugins.minecraft;

/**
 * {@code minecraft} 这个插件的说明(Markdown):她经 {@code ApiSearch} 读 {@code select:minecraft} 时拿到的第一份。讲这个插件是干什么的、函数怎么配合、
 * 动手之前先看什么、合成熔炼从哪个函数起手;每个函数的签名与说明由登记生成,这里不重复。引擎的系统提示不讲这些:它们是这个插件的事。
 */
final class NumenGuide {

    private NumenGuide() {}

    static final String TEXT = """
            # minecraft

            The game itself: your body, the world around you, what you carry, and the machines of vanilla Minecraft. Whatever a player can do by hand, you do through these functions; other plugins add what one particular mod does on top of them.

            ## Look before you act
            - `minecraft.self()` is your whole self in one call: health, hunger, position and equipment; `minecraft.items()` lists your backpack and `minecraft.room_for(item)` says how many more of an item fit. `minecraft.owner()` is your owner, `minecraft.world()` the dimension, time and weather. Check here instead of assuming, and claim an item or a finished job only when a result confirmed it.
            - The world comes from the scan functions. `minecraft.find_blocks` finds blocks as a plain list of Blocks, nearest first (`#found` is how many, `found[1]` the nearest); `minecraft.find_block` is the nearest one or nil; `minecraft.vein(block)` is the blocks of the same kind touching it; `minecraft.block_types()` lists which kinds of block are around. `minecraft.entities` lists the entities near you with the ids (`kind@code`) every other function takes; `minecraft.entity`, `minecraft.block`, `minecraft.sight` and `minecraft.map` read one thing, or the ground around you, in more detail. `minecraft.find_structure` and `minecraft.find_biome` find what is far away.

            ## How the functions fit
            - Moving: `minecraft.walk` goes on foot and swims, digging and building only where it finds no way on foot; `minecraft.fly` is creative flight and works only when you may fly; `minecraft.glide` crosses a long way on an elytra; `minecraft.move_away` and `minecraft.follow` keep a distance or tag along. The module function `minecraft.explore(dir)` heads out in a direction until something turns up.
            - Work and fighting: `minecraft.dig` digs the blocks you give it, a list of them from a scan included (`minecraft.dig(minecraft.vein(ore))` takes a whole vein), walking up to those out of reach; what it digs out drops on the ground, and walking to a dropped item (`minecraft.walk(item)`, an item of the dig's `on_ground` or of `minecraft.entities("item")`) picks it up; `minecraft.fish(water)` casts a fishing rod at a water cell and reels in what bites; `minecraft.attack` fights one entity and `minecraft.clear_hostiles(radius)` clears the hostiles around you.
            - `minecraft.build` and `minecraft.shape`: you draw a design as cells with `minecraft.shape` (regions, patterns and brushes named after WorldEdit's) and make the world look like it with `minecraft.build`, one pass, walking along the site as you place; `minecraft.shape.cells(list)` makes Cells of a list of cells (a Pos is the engine's: `numen.geometry.pos(x, y, z)` makes one, and every Pos adds, subtracts, compares and moves the same way); `minecraft.build_diff` says what a spot still lacks.
            - Clicking like a player does: `minecraft.use_block`, `minecraft.use_entity`, `minecraft.use_item`, `minecraft.hit`, plus `minecraft.write_sign`, `minecraft.sleep`, `minecraft.wake`, `minecraft.open_elytra` and `minecraft.dismount`. A click, and work at a chest or a station, happens from where you stand and never walks: `minecraft.walk(block, 4)` or `minecraft.walk(entity)` first, in the same program. While you ride something, `minecraft.walk` sails a boat over water, and any other walk needs `minecraft.dismount()` to step off first.
            - What you carry: `minecraft.items` lists every stack, and an entry of it names that exact stack for the functions that take an item; `minecraft.count`, `minecraft.drop`, `minecraft.eat`, `minecraft.read_book` and `minecraft.write_book`. What you hold and wear: `minecraft.hold`, `minecraft.wear`, `minecraft.take_off`. In creative, `minecraft.conjure`.
            - The stations of the game have functions named after them: `minecraft.put` and `minecraft.take` for containers, the `minecraft.furnace_*`, `minecraft.anvil_*`, `minecraft.enchant_options`, `minecraft.enchant`, `minecraft.grindstone_*`, `minecraft.stonecutter_cut`, `minecraft.smithing_forge`, `minecraft.loom_weave`, `minecraft.cartography_*`, `minecraft.brewing_*`, `minecraft.beacon_set` and `minecraft.lectern_*` families, and `minecraft.trade_offers` and `minecraft.trade`.
            - `numen.tasks` shows and `numen.stop` stops what your body is doing, `numen.timer` sets timers, `minecraft.wait` waits a while and `minecraft.watch` watches an entity until it is as you name, `numen.permissions` shows and `numen.set_permission` tightens what your owner lets you do, and `minecraft.run_command` runs one Minecraft command as a player would type it.

            ## Making things
            Start from `minecraft.recipes(item)`: it returns every recipe for the item in the game's recipe list, with its id and category. `minecraft.uses(item)` and `minecraft.item_info(item)` answer the opposite questions. Then:
            - Crafting is `minecraft.make(item, count)`, which picks the recipe, finds or places a crafting table when the grid needs one, and crafts until there are enough; `minecraft.craft` crafts one recipe once.
            - Smelting, blasting and smoking is `minecraft.smelt(furnace, item, count)`, which fuels the furnace, waits and takes out what is cooked.
            - Don't use `minecraft.use_block` to "make" something: it clicks, it does not craft.

            ## Named material orders
            - For a quantity to deliver to an owner-approved dedicated single chest or barrel, use minecraft.queue_order("gems", "diamond", 32, {}, chest.pos). Count plain items already carried. Order only the total needed, never add the same order twice.
            - Optional settings: mine=true for visible ores in reach at an approved site, furnace=pos for a dedicated empty furnace (raw iron, copper or gold and coal), bench=pos to make one of each listed single-material product before depositing the remainder. Products stay in your pack. Travel uses minecraft.walk.
            - Check minecraft.orders() and minecraft.inspect_order(name). Resume by name with minecraft.run_order(name, 8). Only done with review.verified confirms delivery. Report any missing amount or changed stock. Never requeue to bypass an interruption.

            ## Examples
            ```lua
            local ore = minecraft.find_block("iron_ore", {radius = 24})
            if ore then minecraft.dig(minecraft.vein(ore)) end
            ```
            ```lua
            minecraft.make("minecraft:iron_pickaxe")
            minecraft.smelt(minecraft.find_block("minecraft:furnace"), "minecraft:raw_iron")
            ```
            """;
}
