package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.Constants;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.scene.LookReceipt;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.scene.ScenePainter;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;

/**
 * 她要一张图:{@code Look}(control 0036)。服务端把她身边那一块世界打成场景({@link ToolAnchor#scene}),主人的客户端照它画出一张图
 * ({@link ScenePainter}),图经 {@link ToolAnchor#keepPicture} 存进她的图片表,结果是一张图加几行字({@link LookReceipt})。
 * 工具只认画图的口,不认识渲染;没有渲染器的宿主不登记它。
 */
public final class LookTool implements NumenTool {

    public static final String NAME = "Look";

    private static final String TARGET = "target";
    private static final String VIEW = "view";
    private static final String RANGE = "range";

    private final ScenePainter painter;

    public LookTool(ScenePainter painter) {
        this.painter = painter;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public String description() {
        return """
                Take a picture of the world and see it yourself. Returns one image and a few lines of text: what the picture is centred on, which way the camera faces, how much is shown, what was cut away, and who is in frame (each entity with its id, the same id every API function takes).

                Use it when shape and layout matter and words are not enough: you are stuck and cannot tell what is in the way, something you built does not look right, or you want to see how a place is laid out before deciding. For facts a program can use (exact blocks, positions, counts, inventories), read them through the API instead: that is exact and costs less.

                The picture is drawn from world data and evenly lit. It shows blocks, fluids and entities as they are, without sky, weather, darkness or shadows. It works at any distance and in any dimension, as long as the place is loaded.

                Views:
                - behind (default): from behind and above the target, looking at it. Blocks between the camera and the target are cut away.
                - above: straight down on the target, north at the top. When the target is under cover, everything above its head is cut away, so you get the floor plan around it.
                - eyes: from your own eyes, toward the target, or the way you are facing when there is no target. Nothing is cut away, so this is the view that shows what blocks your sight.

                One call returns one picture. Looking does not move your body.""";
    }

    @Override
    public Map<String, Object> parameterSchema() {
        return Schema.object()
                .optionalString(TARGET, "What to centre on: an entity id such as cow@3f9a1c, or block coordinates written "
                        + "\"x y z\" such as \"12 64 -30\". Leave it out to centre on yourself.")
                .optionalEnum(VIEW, "Where the camera is: " + String.join(", ", views()) + ". Default: "
                        + SceneRequest.DEFAULT_VIEW.wire() + ".", views())
                .optionalInteger(RANGE, "How many blocks around the centre to show (" + SceneRequest.MIN_RANGE + " to "
                        + SceneRequest.MAX_RANGE + ", default " + SceneRequest.DEFAULT_RANGE + "). A larger range shows "
                        + "more of the place and less detail.", SceneRequest.MIN_RANGE, SceneRequest.MAX_RANGE)
                .build();
    }

    private static String[] views() {
        return Arrays.stream(SceneRequest.View.values()).map(SceneRequest.View::wire).toArray(String[]::new);
    }

    /** 只读:看多少次,世界、她的身体与她的簿子都和看之前一样。 */
    @Override
    public ToolHints hints() {
        return ToolHints.reads("Look");
    }

    @Override
    public boolean returnsPictures() {
        return true;
    }

    /** 面板上读作:看的是什么;看她自己是空串。 */
    @Override
    public String summary(JsonObject args) {
        JsonElement target = args.get(TARGET);
        return target != null && target.isJsonPrimitive() ? target.getAsString().replaceAll("\\s+", " ").strip() : "";
    }

    /** 画图与存图都是异步的,结果在存好的那一刻才交。 */
    @Override
    public void invoke(ToolCall call) {
        SceneRequest request;
        try {
            JsonObject args = call.args();
            request = SceneRequest.parse(text(args, TARGET), text(args, VIEW), whole(args, RANGE));
        } catch (IllegalArgumentException unreadable) {
            call.complete(ToolOutcome.failure(unreadable.getMessage()));
            return;
        }
        SceneRequest asked = request;
        call.ctx().scene(request).whenComplete((reply, failed) -> {
            if (failed != null) {
                fail(call, "the picture could not be requested from the server: ", failed);
            } else if (reply instanceof SceneReply.Refused refused) {
                call.complete(ToolOutcome.failure(refused.why()));
            } else {
                paint(call, asked, ((SceneReply.Delivered) reply).scene());
            }
        });
    }

    private void paint(ToolCall call, SceneRequest request, String scene) {
        painter.paint(scene, request).whenComplete((shot, drawFailed) -> {
            if (drawFailed != null) {
                fail(call, "the picture could not be drawn: ", drawFailed);
                return;
            }
            call.ctx().keepPicture(new Picture("image/jpeg", shot.jpeg())).whenComplete((ref, keepFailed) -> {
                if (keepFailed != null) {
                    fail(call, "the picture could not be stored: ", keepFailed);
                } else {
                    call.complete(ToolOutcome.success(LookReceipt.of(request, shot), List.of(ref)));
                }
            });
        });
    }

    private static void fail(ToolCall call, String step, Throwable failed) {
        Throwable cause = failed instanceof CompletionException && failed.getCause() != null ? failed.getCause() : failed;
        Constants.LOG.error("[numen-look] {}{}", step, cause.toString(), cause);
        call.complete(ToolOutcome.failure(step + (cause.getMessage() != null ? cause.getMessage() : cause.toString())));
    }

    /** 一项文字参数;没有或是 null 是 null,不是文字是错。 */
    private static String text(JsonObject args, String key) {
        JsonElement value = args.get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (!value.isJsonPrimitive()) {
            throw new IllegalArgumentException("argument '" + key + "' must be text");
        }
        return value.getAsString();
    }

    /** 一项整数参数;没有或是 null 是 null,不是整数是错。 */
    private static Integer whole(JsonObject args, String key) {
        JsonElement value = args.get(key);
        if (value == null || value.isJsonNull()) {
            return null;
        }
        try {
            return value.getAsInt();
        } catch (RuntimeException notWhole) {
            throw new IllegalArgumentException("argument '" + key + "' must be a whole number from " + SceneRequest.MIN_RANGE
                    + " to " + SceneRequest.MAX_RANGE);
        }
    }
}
