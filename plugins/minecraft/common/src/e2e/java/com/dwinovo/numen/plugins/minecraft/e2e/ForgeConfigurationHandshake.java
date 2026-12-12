package com.dwinovo.numen.plugins.minecraft.e2e;

import com.github.steveice10.mc.protocol.data.handshake.HandshakeIntent;
import com.github.steveice10.mc.protocol.packet.handshake.serverbound.ClientIntentionPacket;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Forge 49 的握手,由原版协议的客户端扮一个模组客户端走完:
 * <ul>
 *   <li>开场的握手包里主机名后缀 {@code \0FORGE},服务端才按模组客户端对待、在配置阶段排上 Forge 的步骤;</li>
 *   <li>这些步骤的消息都在配置阶段的自定义载荷频道 {@code forge:handshake} 上,载荷是 {@code [消息号(varint)][消息体]},
 *       消息号是 Forge 登记它们的顺序:0 确认、1 模组表、2 频道表、3 注册表清单、4 注册表数据、5 配置文件、6 频道对不上;</li>
 *   <li>消息 1(模组表)回一张空表;消息 2(频道表)回这个客户端的频道表:非 {@code numen:} 的照抄服务端的,
 *       {@code numen:} 的只列本客户端登记了的;消息 3 与 4(注册表清单、各张注册表)各回一个消息 0(确认,带原来的令牌);
 *       消息 5(配置文件)不回;消息 6 是服务端点名说频道对不上,这里记下,随后它断开。</li>
 * </ul>
 * 服务端对每条频道各有"接受对端什么版本"的谓词,没列出来的当对端没有这条频道;所以带不带 Numen 的频道,就是频道表里列不列它们。
 */
final class ForgeConfigurationHandshake {

    /** 握手消息所在的配置阶段频道。 */
    static final String CHANNEL = "forge:handshake";

    private static final String MARKER = "\0FORGE";
    private static final String OWN = "numen:";

    private static final int ACKNOWLEDGE = 0;
    private static final int MOD_VERSIONS = 1;
    private static final int CHANNEL_VERSIONS = 2;
    private static final int REGISTRY_LIST = 3;
    private static final int REGISTRY_DATA = 4;
    private static final int CHANNEL_MISMATCH = 6;

    private final List<String> channels;
    private volatile Set<String> rejected = Set.of();

    ForgeConfigurationHandshake(List<String> channels) {
        this.channels = channels;
    }

    /** 开场的握手包:登录的那一个带上模组客户端的标记,查服务器状态的不动。 */
    ClientIntentionPacket intention(ClientIntentionPacket vanilla) {
        if (vanilla.getIntent() != HandshakeIntent.LOGIN) {
            return vanilla;
        }
        return vanilla.withHostname(vanilla.getHostname() + MARKER);
    }

    /** 服务端在 {@link #CHANNEL} 上发来的一条消息的回复;{@code null} 是这一条不回。 */
    byte[] answer(byte[] data) {
        ByteBuf message = Unpooled.wrappedBuffer(data);
        return switch (readVarInt(message)) {
            case MOD_VERSIONS -> modVersionsReply();
            case CHANNEL_VERSIONS -> channelVersionsReply(message);
            case REGISTRY_LIST, REGISTRY_DATA -> acknowledge(readVarInt(message));
            case CHANNEL_MISMATCH -> {
                mismatch(message);
                yield null;
            }
            default -> null;
        };
    }

    /** 服务端点名说"对不上"的频道。 */
    Set<String> rejectedChannels() {
        return rejected;
    }

    /**
     * 模组客户端的连接上服务端不剥掉模组的东西:指令树里带着 Forge 自己的参数类型(编号排在原版那些之后),原版协议的库读到它就越界。
     * 这个客户端不用指令树,只认出自 {@code CommandParser.from} 的这一种错。
     */
    boolean tolerates(Throwable cause) {
        return cause instanceof ArrayIndexOutOfBoundsException
                && cause.getStackTrace().length > 0
                && cause.getStackTrace()[0].getClassName().endsWith(".CommandParser")
                && cause.getStackTrace()[0].getMethodName().equals("from");
    }

    /** 消息 1:这个客户端没有要报的模组。 */
    private static byte[] modVersionsReply() {
        ByteBuf out = Unpooled.buffer();
        writeVarInt(out, MOD_VERSIONS);
        writeVarInt(out, 0);
        return toBytes(out);
    }

    /** 消息 2:服务端的频道表里,非 {@code numen:} 的照抄,{@code numen:} 的只留本客户端登记了的。 */
    private byte[] channelVersionsReply(ByteBuf offered) {
        Map<String, Integer> own = new LinkedHashMap<>();
        int count = readVarInt(offered);
        for (int i = 0; i < count; i++) {
            String id = readString(offered);
            int version = readVarInt(offered);
            if (!id.startsWith(OWN) || channels.contains(id)) {
                own.put(id, version);
            }
        }
        ByteBuf out = Unpooled.buffer();
        writeVarInt(out, CHANNEL_VERSIONS);
        writeVarInt(out, own.size());
        own.forEach((id, version) -> {
            writeString(out, id);
            writeVarInt(out, version);
        });
        return toBytes(out);
    }

    private static byte[] acknowledge(int token) {
        ByteBuf out = Unpooled.buffer();
        writeVarInt(out, ACKNOWLEDGE);
        writeVarInt(out, token);
        return toBytes(out);
    }

    /** 消息 6:版本不对的频道(频道名、收到的、自己有的)与缺的频道;随后服务端断开这条连接(线上没有断开的话)。 */
    private void mismatch(ByteBuf data) {
        Set<String> named = new LinkedHashSet<>();
        int mismatched = readVarInt(data);
        for (int i = 0; i < mismatched; i++) {
            named.add(readString(data));
            readString(data);
            readString(data);
        }
        int missing = readVarInt(data);
        for (int i = 0; i < missing; i++) {
            named.add(readString(data));
        }
        rejected = named;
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
