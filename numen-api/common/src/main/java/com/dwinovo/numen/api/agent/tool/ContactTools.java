package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.contact.Contacts;
import com.dwinovo.numen.api.contact.Reply;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * 她的三个联系人工具:列出联系人、读一个联系人的消息、发一条消息。三个都只把参数交给座位上的服务端({@link ToolAnchor}),结果是服务端写好的英文,
 * 原样转交——联系人在服务端的数据库里,哪条读过、发给谁叫醒谁都只由服务端算。被拒绝是一次失败的调用,原因在文字里。
 * 属于引擎:没有任何插件的名字。
 */
public final class ContactTools {

    private ContactTools() {
    }

    /** 一个联系人工具:参数怎么读、怎么问服务端不同,收尾一样。 */
    private abstract static class Tool implements NumenTool {

        @Override
        public final void invoke(ToolCall call) {
            CompletableFuture<Reply> asked;
            try {
                asked = ask(call.args(), call.ctx());
            } catch (IllegalArgumentException bad) {
                call.complete(ToolOutcome.failure(bad.getMessage()));
                return;
            }
            asked.whenComplete((reply, failed) -> {
                if (failed != null) {
                    Throwable cause = failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
                    call.complete(ToolOutcome.failure(cause.getMessage()));
                } else {
                    call.complete(reply.refused() ? ToolOutcome.failure(reply.text()) : ToolOutcome.success(reply.text()));
                }
            });
        }

        /** 读参数、问服务端。参数不对抛 {@link IllegalArgumentException},消息写给她看。 */
        abstract CompletableFuture<Reply> ask(JsonObject args, ToolAnchor anchor);
    }

    /** 她的联系人,每个带种类与未读数。 */
    public static final class ListContacts extends Tool {

        public static final String NAME = "ListContacts";

        @Override
        public String name() {
            return NAME;
        }

        @Override
        public String description() {
            return "Lists your contacts: the people, companions and groups you can exchange messages with, and how many unread "
                    + "messages each has. Your owner is not a contact: what you say directly already reaches your owner. "
                    + "Only your owner adds contacts and puts you in groups.";
        }

        /** 只看,不动世界也不动她自己的东西。 */
        @Override
        public ToolHints hints() {
            return ToolHints.reads("List contacts");
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Schema.none();
        }

        @Override
        CompletableFuture<Reply> ask(JsonObject args, ToolAnchor anchor) {
            return anchor.listContacts();
        }
    }

    /** 读一个联系人的消息;读到的算她读过了。 */
    public static final class ReadMessages extends Tool {

        public static final String NAME = "ReadMessages";
        private static final String CONTACT = "contact";
        private static final String BEFORE = "before";
        private static final String LIMIT = "limit";

        @Override
        public String name() {
            return NAME;
        }

        @Override
        public String description() {
            return "Reads messages of one contact or group. Without \"before\" it returns what you have not read yet and marks "
                    + "it read. Messages that woke you were already shown to you; use this for a chat that ListContacts or "
                    + "the unread note says has more.";
        }

        /** 看消息,不动世界;但读到哪了是她的一份状态,读一次她的未读就少了,所以不算只读。不毁东西,同样的参数再读没有额外的效果。 */
        @Override
        public ToolHints hints() {
            return new ToolHints("Read messages", false, false, true, false);
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Schema.object()
                    .string(CONTACT, "The contact or group to read: an id from ListContacts.")
                    .optionalInteger(BEFORE, "Read the messages before this message number instead of the unread ones.")
                    .optionalInteger(LIMIT, "How many messages at most (default " + Contacts.DEFAULT_READ + ").", 1, Contacts.MAX_READ)
                    .build();
        }

        @Override
        public String summary(JsonObject args) {
            return Objects.requireNonNullElse(text(args, CONTACT), "");
        }

        @Override
        CompletableFuture<Reply> ask(JsonObject args, ToolAnchor anchor) {
            String contact = required(args, CONTACT);
            Long before = args.get(BEFORE) == null || args.get(BEFORE).isJsonNull() ? null : args.get(BEFORE).getAsLong();
            int limit = args.get(LIMIT) == null || args.get(LIMIT).isJsonNull() ? Contacts.DEFAULT_READ : args.get(LIMIT).getAsInt();
            if (limit < 1 || limit > Contacts.MAX_READ) {
                throw new IllegalArgumentException("'" + LIMIT + "' is between 1 and " + Contacts.MAX_READ + "; got " + limit);
            }
            return anchor.readMessages(contact, before, limit);
        }
    }

    /** 发一条消息:她的话到联系人那里的唯一一条路。 */
    public static final class SendMessage extends Tool {

        public static final String NAME = "SendMessage";
        private static final String TO = "to";
        private static final String MESSAGE = "message";
        private static final String EVERYONE = "everyone";

        @Override
        public String name() {
            return NAME;
        }

        @Override
        public String description() {
            return "Sends one message to a contact or a group. This is the only way your words reach anyone but your owner. "
                    + "In a group, write @Name to address a member; a companion only wakes when addressed. Say it once and in "
                    + "full. A reply may not come right away: when it does it reaches you as a new message (in a group, a "
                    + "companion's reply only if it addresses you; otherwise it waits among your unread messages), so after "
                    + "sending there is nothing to wait for or re-read.";
        }

        /** 发出去的话收不回,再发一次就是再说一遍;对方是别人,不只是她自己的簿子。 */
        @Override
        public ToolHints hints() {
            return new ToolHints("Send a message", false, false, false, true);
        }

        @Override
        public Map<String, Object> parameterSchema() {
            return Schema.object()
                    .string(TO, "The contact or group to send to: an id from ListContacts.")
                    .string(MESSAGE, "What to say.")
                    .optionalBool(EVERYONE, "Groups only: wake every companion in the group.")
                    .build();
        }

        /** 发给谁。说了什么不在这一句里:那是聊天里的内容,不是这一步的名目。 */
        @Override
        public String summary(JsonObject args) {
            return Objects.requireNonNullElse(text(args, TO), "");
        }

        @Override
        CompletableFuture<Reply> ask(JsonObject args, ToolAnchor anchor) {
            String to = required(args, TO);
            String message = required(args, MESSAGE);
            JsonElement everyone = args.get(EVERYONE);
            return anchor.sendMessage(to, message, everyone != null && everyone.isJsonPrimitive() && everyone.getAsBoolean());
        }
    }

    /** 一个字符串参数;没给、不是字符串或是空白是 null。 */
    private static String text(JsonObject args, String name) {
        JsonElement value = args.get(name);
        return value != null && value.isJsonPrimitive() && !value.getAsString().isBlank() ? value.getAsString() : null;
    }

    private static String required(JsonObject args, String name) {
        String value = text(args, name);
        if (value == null) {
            throw new IllegalArgumentException("argument '" + name + "' is missing");
        }
        return value;
    }
}
