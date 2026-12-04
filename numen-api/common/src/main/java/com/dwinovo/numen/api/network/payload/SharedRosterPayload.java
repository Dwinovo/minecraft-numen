package com.dwinovo.numen.api.network.payload;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.network.NumenPayload;
import com.dwinovo.numen.api.network.Wire;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/** 单独的共享目录;owned 行只给主人显示开关,其他行仅授予聊天。 */
public record SharedRosterPayload(List<Entry> entries) implements NumenPayload, Wire.Fragmentable {
    public record Entry(UUID uuid, String name, boolean owned, boolean shared, boolean publicChat) {
        public Entry(UUID uuid, String name, boolean owned, boolean shared) { this(uuid, name, owned, shared, false); }
    }
    public static final ResourceLocation ID = new ResourceLocation(Constants.MOD_ID, "shared_roster");

    @Override
    public ResourceLocation id() {
        return ID;
    }
    @Override
    public void write(FriendlyByteBuf b) {
        b.writeCollection(entries, (out, e) -> {
            out.writeUUID(e.uuid());
            Wire.writeText(out, e.name());
            out.writeBoolean(e.owned());
            out.writeBoolean(e.shared());
            out.writeBoolean(e.publicChat());
        });
    }
    public static SharedRosterPayload read(FriendlyByteBuf b) {
        return new SharedRosterPayload(Wire.readList(b, 4096, in -> new Entry(in.readUUID(), Wire.readText(in), in.readBoolean(), in.readBoolean(), in.readBoolean())));
    }

    public static void handle(SharedRosterPayload p) {
        com.dwinovo.numen.api.network.ClientPayloadSink.sharedRoster.accept(p);
    }
}
