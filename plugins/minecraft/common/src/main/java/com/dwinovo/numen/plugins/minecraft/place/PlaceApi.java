package com.dwinovo.numen.plugins.minecraft.place;

import com.dwinovo.numen.api.NumenApi;
import com.dwinovo.numen.api.sdk.Doc;
import com.dwinovo.numen.api.sdk.Example;
import com.dwinovo.numen.api.sdk.Fn;
import com.dwinovo.numen.api.sdk.Job;
import com.dwinovo.numen.api.sdk.Note;
import com.dwinovo.numen.api.sdk.Omitted;
import com.dwinovo.numen.api.sdk.SeeAlso;
import com.dwinovo.numen.api.sdk.ServerCall;
import com.dwinovo.numen.plugins.minecraft.nav.Walked;
import com.dwinovo.numen.plugins.minecraft.task.move.Arrival;
import com.dwinovo.numen.plugins.minecraft.task.move.Where;
import com.dwinovo.numen.plugins.minecraft.tools.work.MoveApi;
import com.dwinovo.numen.script.ApiError;
import com.dwinovo.numen.script.ErrorKind;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Optional;

/** 名字只在服务端查一次；交给原有动作的是确定的格子，路上不会换成另一只更近的箱子。 */
public final class PlaceApi {
    private PlaceApi() {}

    public static void install(NumenApi numen) {
        numen.command(PlaceCommands.verb());
        numen.api(PlaceApi.class);
    }

    public record Remember(@Doc("The place name, in your owner's words.") String name,
                           @Doc("Words describing what it is for, separated by commas or spaces.")
                           @Omitted("no new tags") Optional<String> tags) {}

    public record PlaceQuery(@Doc("A saved place name or a unique tag.") String query) {}

    @Fn("Save the block you are looking at under a name in your owner's place book.")
    @Example("minecraft.remember_place(\"bedside chest\", {tags = \"ores,storage\"})")
    @Note("Aim from within five blocks. When you see no block, this records the block underfoot. "
            + "Reusing a name in the same dimension updates its position and merges its tags. Returns the entry with the saved position.")
    @SeeAlso({"minecraft.place_pos", "minecraft.places", "minecraft.walk_to_place"})
    public static String rememberPlace(ServerCall call, Remember args) {
        String name = PlaceBook.cleanName(args.name());
        if (PlaceBook.normalize(name).isBlank() || name.length() > PlaceBook.MAX_NAME_CHARS) {
            throw new ApiError(ErrorKind.BAD_ARGUMENT,
                    "Use a nonempty name of at most " + PlaceBook.MAX_NAME_CHARS + " characters.", null);
        }
        var her = call.her();
        BlockPos pos = PlaceBook.aimPosition(her, her.level());
        PlaceBook.Place saved = book(call).remember(name, PlaceBook.splitTags(args.tags().orElse("")),
                her.level().dimension(), pos, PlaceBook.blockIdAt(her.level(), pos), "");
        if (saved == null) {
            throw new ApiError(ErrorKind.FAILED, "The place book is full.", "Ask before forgetting a place.");
        }
        return saved.line();
    }

    @Fn("List saved places with their names, dimensions, positions and tags.")
    @Example("minecraft.places()")
    @SeeAlso({"minecraft.place_pos", "minecraft.remember_place"})
    public static List<String> places(ServerCall call) {
        return book(call).all().stream().map(PlaceBook.Place::line).toList();
    }

    @Fn("Resolve one saved name or tag to its exact Pos in this dimension.")
    @Example("minecraft.use_block(minecraft.place_pos(\"bedside chest\"))")
    @Example("minecraft.put(minecraft.place_pos(\"ores\"), \"minecraft:raw_iron\")")
    @Note("An ambiguous name or a place in another dimension fails. For walking use minecraft.walk_to_place.")
    @SeeAlso({"minecraft.remember_place", "minecraft.places", "minecraft.walk_to_place"})
    public static BlockPos placePos(ServerCall call, PlaceQuery args) {
        return book(call).resolve(args.query(), call.her().level().dimension());
    }

    @Fn("Walk beside a saved place identified by name or tag.")
    @Example("minecraft.walk_to_place(\"bedside chest\")")
    @Note("Stops within two blocks of the saved cell. Uses the same walking rules as minecraft.walk.")
    @SeeAlso({"minecraft.place_pos", "minecraft.walk"})
    public static Job<Walked> walkToPlace(ServerCall call, PlaceQuery args) {
        // walk(Pos) 默认走入这一格，工作方块必须走到旁边，避免为了站进去挖掉它。
        return MoveApi.walk(call, new MoveApi.Walk(new Where.Cell(placePos(call, args), null),
                Optional.of(Arrival.BESIDE)));
    }

    @Fn("Forget one named place in your owner's place book, on the owner's request.")
    @Example("minecraft.forget_place(\"old camp\")")
    @SeeAlso({"minecraft.places", "minecraft.remember_place"})
    public static void forgetPlace(ServerCall call, PlaceQuery args) {
        PlaceBook book = book(call);
        var here = call.her().level().dimension();
        if (!book.forget(args.query(), here)) {
            PlaceBook.Match match = book.find(args.query());
            if (match.found()) {
                PlaceBook.Place found = match.place();
                if (!found.dimension().equals(here)) {
                    throw new ApiError(ErrorKind.FAILED,
                            found.name() + " is in " + PlaceBook.dimId(found.dimension())
                                    + ", you are in " + PlaceBook.dimId(here)
                                    + ". Enter that dimension and pass its exact name to forget it.",
                            null);
                }
                throw new ApiError(ErrorKind.BAD_ARGUMENT,
                        "Forgetting requires the exact place name in this dimension. Use \""
                                + found.name() + "\" to forget it.",
                        null);
            }
            throw new ApiError(ErrorKind.NOT_FOUND, book.renderMiss(args.query(), match), null);
        }
    }

    private static PlaceBook book(ServerCall call) {
        try {
            return PlaceBook.get(call.her().getServer(), call.her().getOwnerUuid());
        } catch (IllegalStateException e) {
            throw new ApiError(ErrorKind.FAILED,
                    "The place book could not be read and is locked read-only to avoid overwriting it.", null);
        }
    }
}
