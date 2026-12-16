package com.dwinovo.numen.api.agent.tool;

import com.dwinovo.numen.api.agent.llm.KeptPicture;
import com.dwinovo.numen.api.agent.llm.PictureRef;
import com.dwinovo.numen.api.agent.llm.ToolOutcome;
import com.dwinovo.numen.api.agent.provider.Picture;
import com.dwinovo.numen.api.scene.SceneReply;
import com.dwinovo.numen.api.scene.SceneRequest;
import com.dwinovo.numen.api.scene.ScenePainter;
import com.dwinovo.numen.api.scene.Shot;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 工具 {@code Look}:读参数、问服务端要场景、交给画家画、存图、把图的引用与回执文字放进结果。 */
class LookToolTest {

    private static final Shot SHOT = new Shot(new Picture("image/jpeg", new byte[] {1, 2, 3}), "south", 25, 25, 25, List.of(), List.of(), List.of(),
            List.of(), List.of(), 0, false);

    /** 一次调用里各处的见闻。 */
    private static final class Run {
        final List<SceneRequest> asked = new ArrayList<>();
        final List<String> painted = new ArrayList<>();
        final List<Picture> kept = new ArrayList<>();
        CompletableFuture<SceneReply> sceneReply = CompletableFuture.completedFuture(new SceneReply.Delivered("the-scene"));
        CompletableFuture<Shot> shot = CompletableFuture.completedFuture(SHOT);
        CompletableFuture<KeptPicture> kept1 = CompletableFuture.completedFuture(
                new KeptPicture(new PictureRef("pic-1", "image/jpeg"), ""));
        final AtomicReference<String> result = new AtomicReference<>();

        /** 只有 {@code scene} 与 {@code keepPicture} 在这里用得上,别的一碰就错。 */
        ToolAnchor anchor() {
            return (ToolAnchor) Proxy.newProxyInstance(ToolAnchor.class.getClassLoader(), new Class<?>[] {ToolAnchor.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "scene" -> {
                            asked.add((SceneRequest) args[0]);
                            yield sceneReply;
                        }
                        case "keepPicture" -> {
                            kept.add((Picture) args[0]);
                            yield kept1;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        ScenePainter painter() {
            return (scene, request) -> {
                painted.add(scene);
                return shot;
            };
        }

        JsonObject run(String args) {
            new LookTool(painter()).invoke(new ToolCall("l1", LookTool.NAME, args, anchor(), result::set));
            return JsonParser.parseString(result.get()).getAsJsonObject();
        }
    }

    @Test
    void theThreeItemsAreOptionalAndDefaultWhenLeftOut() {
        Run run = new Run();

        JsonObject result = run.run("{}");

        assertTrue(result.get("success").getAsBoolean(), result.toString());
        assertEquals(List.of(SceneRequest.parse(null, null, null)), run.asked);
        assertEquals(Optional.empty(), run.asked.get(0).target());
    }

    @Test
    void aSuccessCarriesTheReceiptAndAReferenceToTheKeptPicture() {
        Run run = new Run();

        JsonObject result = run.run("{\"target\": \"cow@3f9a1c\", \"view\": \"above\", \"range\": 20}");

        assertTrue(result.get("success").getAsBoolean(), result.toString());
        assertEquals("above", run.asked.get(0).view().wire());
        assertEquals(20, run.asked.get(0).range());
        assertEquals(List.of("the-scene"), run.painted);
        assertEquals(1, run.kept.size());
        assertEquals("image/jpeg", run.kept.get(0).mediaType());
        assertEquals(List.of(1, 2, 3), List.of((int) run.kept.get(0).data()[0], (int) run.kept.get(0).data()[1], (int) run.kept.get(0).data()[2]));
        assertEquals(List.of(new PictureRef("pic-1", "image/jpeg")), ToolOutcome.pictures(run.result.get()));
        assertTrue(ToolOutcome.modelText(run.result.get()).startsWith("Picture: above view of cow@3f9a1c, camera looking south."),
                ToolOutcome.modelText(run.result.get()));
    }

    @Test
    void anArgumentThatCannotBeReadIsAFailureAndNobodyIsAsked() {
        for (String bad : List.of("{\"view\": \"sideways\"}", "{\"range\": 99}", "{\"target\": \"the cow\"}",
                "{\"range\": \"far\"}", "{\"view\": 3.5e300}", "{\"target\": [1]}")) {
            Run run = new Run();

            JsonObject result = run.run(bad);

            assertFalse(result.get("success").getAsBoolean(), bad + " -> " + result);
            assertTrue(run.asked.isEmpty(), bad);
            assertTrue(run.painted.isEmpty(), bad);
        }
        assertTrue(new Run().run("{\"view\": \"sideways\"}").get("message").getAsString().contains("unknown view 'sideways'"));
        assertTrue(new Run().run("{\"range\": 99}").get("message").getAsString().contains("range 99 is out of bounds"));
    }

    @Test
    void aRefusalFromTheServerIsAFailureWithItsSentenceAndNothingIsDrawn() {
        Run run = new Run();
        run.sceneReply = CompletableFuture.completedFuture(new SceneReply.Refused("no cow@3f9a1c nearby"));

        JsonObject result = run.run("{\"target\": \"cow@3f9a1c\"}");

        assertFalse(result.get("success").getAsBoolean());
        assertEquals("no cow@3f9a1c nearby", result.get("message").getAsString());
        assertTrue(run.painted.isEmpty());
        assertTrue(run.kept.isEmpty());
    }

    @Test
    void aDrawingThatFailsSaysWhichStepFailedAndStoresNothing() {
        Run run = new Run();
        run.shot = CompletableFuture.failedFuture(new IllegalStateException("no framebuffer"));

        JsonObject result = run.run("{}");

        assertFalse(result.get("success").getAsBoolean());
        assertEquals("the picture could not be drawn: no framebuffer", result.get("message").getAsString());
        assertTrue(run.kept.isEmpty());
    }

    @Test
    void aStoringThatFailsSaysWhichStepFailed() {
        Run run = new Run();
        run.kept1 = CompletableFuture.failedFuture(new IllegalStateException("picture is over the limit"));

        JsonObject result = run.run("{}");

        assertFalse(result.get("success").getAsBoolean());
        assertEquals("the picture could not be stored: picture is over the limit", result.get("message").getAsString());
        assertNull(ToolOutcome.pictures(run.result.get()).stream().findAny().orElse(null));
    }

    @Test
    void aServerThatCannotBeAskedIsAFailureToo() {
        Run run = new Run();
        run.sceneReply = CompletableFuture.failedFuture(new IllegalStateException("the seat is closed"));

        JsonObject result = run.run("{}");

        assertFalse(result.get("success").getAsBoolean());
        assertEquals("the picture could not be requested from the server: the seat is closed", result.get("message").getAsString());
    }

    @Test
    void theSchemaTakesItsValuesAndBoundsFromTheRequestConstants() {
        Map<String, Object> schema = new LookTool(new Run().painter()).parameterSchema();

        @SuppressWarnings("unchecked")
        Map<String, Object> properties = (Map<String, Object>) schema.get("properties");
        @SuppressWarnings("unchecked")
        Map<String, Object> view = (Map<String, Object>) properties.get("view");
        @SuppressWarnings("unchecked")
        Map<String, Object> range = (Map<String, Object>) properties.get("range");
        assertEquals(List.of("behind", "above", "eyes"), view.get("enum"));
        assertEquals(SceneRequest.MIN_RANGE, range.get("minimum"));
        assertEquals(SceneRequest.MAX_RANGE, range.get("maximum"));
        assertEquals(List.of(), schema.get("required"));
        assertTrue(new LookTool(new Run().painter()).returnsPictures());
        assertTrue(new LookTool(new Run().painter()).hints().readOnly());
    }

    @Test
    void thePanelReadsTheTargetAndNothingWhenThereIsNone() {
        LookTool tool = new LookTool(new Run().painter());

        assertEquals("cow@3f9a1c", tool.summary(JsonParser.parseString("{\"target\": \" cow@3f9a1c \"}").getAsJsonObject()));
        assertEquals("", tool.summary(new JsonObject()));
    }
}
