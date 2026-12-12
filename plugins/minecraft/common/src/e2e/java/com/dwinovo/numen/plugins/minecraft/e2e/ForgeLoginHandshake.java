package com.dwinovo.numen.plugins.minecraft.e2e;

import com.github.steveice10.mc.protocol.data.handshake.HandshakeIntent;
import com.github.steveice10.mc.protocol.packet.handshake.serverbound.ClientIntentionPacket;
import com.github.steveice10.mc.protocol.packet.login.clientbound.ClientboundCustomQueryPacket;
import com.github.steveice10.mc.protocol.packet.login.serverbound.ServerboundCustomQueryPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.kyori.adventure.text.Component;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Forge 47(FML3)的登录握手,由原版协议的客户端扮一个模组客户端走完:
 * <ul>
 *   <li>开场的握手包里主机名后缀 {@code \0FML3\0},服务端才按模组客户端对待、走 FML 的握手;</li>
 *   <li>服务端发来的每条查询都在频道 {@code fml:loginwrapper} 上,载荷是 {@code 目标频道名、字节数(varint)、字节},这里目标只有
 *       {@code fml:handshake},字节是 {@code [1 字节消息号][消息体]};回复也是这一套外壳,查询号照抄被回复的那条;</li>
 *   <li>消息 5(模组数据)不回;消息 1(模组与频道清单)回消息 2:模组照抄,频道表里非 {@code numen:} 的照抄服务端的,
 *       {@code numen:} 的只列本客户端登记了的,注册表表空;消息 3(注册表)与 4(配置)各回一个消息 99(确认);
 *       消息 6(服务端点名说频道对不上)是服务端要断开的通知,模组客户端收到就以那句话断开,这里记下;</li>
 * </ul>
 * 服务端对每条频道各有"接受对端什么版本"的谓词,没列出来的当对端没有这条频道;所以带不带 Numen 的频道,就是频道表里列不列它们。
 */
final class ForgeLoginHandshake implements LoginHandshake {

    private static final String MARKER = "\0FML3\0";
    private static final String WRAPPER = "fml:loginwrapper";
    private static final String HANDSHAKE = "fml:handshake";
    private static final String OWN = "numen:";
    /** Forge 的客户端收到消息 6 时断开用的话(HandshakeHandler#handleModMismatchData)。 */
    private static final String MISMATCH = "Connection closed - mismatched mod channel list";

    private static final int MOD_LIST = 1;
    private static final int MOD_LIST_REPLY = 2;
    private static final int REGISTRY = 3;
    private static final int CONFIG = 4;
    private static final int MOD_DATA = 5;
    private static final int CHANNEL_MISMATCH = 6;
    private static final int ACKNOWLEDGE = 99;

    private final List<String> channels;
    private volatile Component refusal;
    private volatile Set<String> rejected = Set.of();

    ForgeLoginHandshake(List<String> channels) {
        this.channels = channels;
    }

    @Override
    public ClientIntentionPacket intention(ClientIntentionPacket vanilla) {
        if (vanilla.getIntent() != HandshakeIntent.LOGIN) {
            return vanilla;
        }
        return vanilla.withHostname(vanilla.getHostname() + MARKER);
    }

    @Override
    public ServerboundCustomQueryPacket answer(ClientboundCustomQueryPacket query) {
        if (!query.getChannel().equals(WRAPPER)) {
            return new ServerboundCustomQueryPacket(query.getMessageId(), null);
        }
        ByteBuf wrapped = Unpooled.wrappedBuffer(query.getData());
        String target = readString(wrapped);
        ByteBuf message = wrapped.readSlice(readVarInt(wrapped));
        if (!target.equals(HANDSHAKE)) {
            return new ServerboundCustomQueryPacket(query.getMessageId(), null);
        }
        return switch (message.readUnsignedByte()) {
            case MOD_LIST -> reply(query, modListReply(message));
            case REGISTRY, CONFIG -> reply(query, new byte[] {ACKNOWLEDGE});
            case MOD_DATA -> null;
            case CHANNEL_MISMATCH -> {
                mismatch(message);
                yield null;
            }
            default -> new ServerboundCustomQueryPacket(query.getMessageId(), null);
        };
    }

    /**
     * 模组客户端的连接上服务端不剥掉模组的东西:指令树里带着 Forge 自己的参数类型(编号排在原版那些之后),原版协议的库读到它就越界。
     * 这个客户端不用指令树,只认出自 {@code CommandParser.from} 的这一种错。
     */
    @Override
    public boolean tolerates(Throwable cause) {
        return cause instanceof ArrayIndexOutOfBoundsException
                && cause.getStackTrace().length > 0
                && cause.getStackTrace()[0].getClassName().endsWith(".CommandParser")
                && cause.getStackTrace()[0].getMethodName().equals("from");
    }

    @Override
    public Component refusal() {
        return refusal;
    }

    @Override
    public Set<String> rejectedChannels() {
        return rejected;
    }

    /** 消息 2:这个客户端的模组、频道与(空的)注册表。 */
    private byte[] modListReply(ByteBuf modList) {
        List<String> mods = readStrings(modList);
        Map<String, String> offered = new LinkedHashMap<>();
        int count = readVarInt(modList);
        for (int i = 0; i < count; i++) {
            String id = readString(modList);
            String version = readString(modList);
            if (!id.startsWith(OWN) || channels.contains(id)) {
                offered.put(id, version);
            }
        }
        ByteBuf out = Unpooled.buffer();
        out.writeByte(MOD_LIST_REPLY);
        writeVarInt(out, mods.size());
        mods.forEach(mod -> writeString(out, mod));
        writeVarInt(out, offered.size());
        offered.forEach((id, version) -> {
            writeString(out, id);
            writeString(out, version);
        });
        writeVarInt(out, 0);
        return toBytes(out);
    }

    /** 消息 6:服务端说对不上的频道(频道名与版本),随后它断开;模组客户端以固定的话断开。 */
    private void mismatch(ByteBuf data) {
        Set<String> channels = new LinkedHashSet<>();
        int count = readVarInt(data);
        for (int i = 0; i < count; i++) {
            channels.add(readString(data));
            readString(data);
        }
        rejected = channels;
        refusal = Component.text(MISMATCH);
    }

    private static ServerboundCustomQueryPacket reply(ClientboundCustomQueryPacket query, byte[] message) {
        ByteBuf out = Unpooled.buffer();
        writeString(out, HANDSHAKE);
        writeVarInt(out, message.length);
        out.writeBytes(message);
        return new ServerboundCustomQueryPacket(query.getMessageId(), toBytes(out));
    }

    private static List<String> readStrings(ByteBuf in) {
        int count = readVarInt(in);
        List<String> strings = new java.util.ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            strings.add(readString(in));
        }
        return strings;
    }

    private static int readVarInt(ByteBuf in) {
        int value = 0;
        int shift = 0;
        byte b;
        do {
            b = in.readByte();
            value |= (b & 0x7F) << shift;
            shift += 7;
        } while ((b & 0x80) != 0);
        return value;
    }

    private static void writeVarInt(ByteBuf out, int value) {
        while ((value & ~0x7F) != 0) {
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }

    private static String readString(ByteBuf in) {
        byte[] bytes = new byte[readVarInt(in)];
        in.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static void writeString(ByteBuf out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
    }

    private static byte[] toBytes(ByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }
}
