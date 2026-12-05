package com.dwinovo.numen.api.agent.memory;

import com.dwinovo.numen.api.agent.catalog.Api;
import com.dwinovo.numen.api.agent.catalog.ThinkingTable;
import com.dwinovo.numen.api.agent.http.CancelToken;
import com.dwinovo.numen.api.agent.llm.*;
import com.dwinovo.numen.api.agent.loop.ModelOutcome;
import com.dwinovo.numen.api.agent.provider.*;
import com.google.gson.GsonBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Opt-in model probe; synthetic by default. A game history requires a separately authorized log path. */
public final class CompactionProbe {
    public static void main(String[] args) throws Exception {
        Path out = Path.of(System.getenv("NUMEN_MEMORY_OUT"));
        Files.createDirectories(out);
        Path clone = out.resolve("private-context.jsonl");
        String inputLog = System.getenv("NUMEN_MEMORY_LOG");
        boolean synthetic = inputLog == null || inputLog.isBlank();
        if (!synthetic) Files.copy(Path.of(inputLog), clone);
        String provider = System.getenv().getOrDefault("NUMEN_BENCH_PROVIDER", "openai");
        String base = System.getenv("NUMEN_BENCH_BASE_URL"), model = System.getenv("NUMEN_BENCH_MODEL");
        String compatText = System.getenv("NUMEN_MEMORY_COMPAT");
        var compat = compatText == null ? null : com.google.gson.JsonParser.parseString(compatText).getAsJsonObject();
        // A probe must not silently choose a different wire protocol than the game profile.
        String protocol = System.getenv("NUMEN_BENCH_PROTOCOL");
        LlmEndpoint endpoint = EndpointResolver.resolve(new ConnectionProfile(provider, protocol, model,
                System.getenv("NUMEN_BENCH_API_KEY"), base, "", null, 64000, null, 0, compat, 16384, 20000),
                com.dwinovo.numen.api.agent.catalog.Catalog.bundled(), "");
        if (!endpoint.hasApiKey() || !endpoint.hasUrl()) throw new IllegalArgumentException("Missing probe endpoint environment");
        ConvoLog log = ConvoLog.atFile(clone);
        ConvoState convo = new ConvoState(m -> log.append(m, null));
        if (synthetic) {
            convo.addUser("[对话历史已压缩] 以下是此前全部对话的摘要，请将其作为既成事实继续工作：\n\n"
                    + "Active goal: build a shelter. Home is (100,64,200). "
                    + "Owner constraint: never enter lava to retrieve items. Recovery: return home if the route is unsafe.\n"
                    + "已完成旧区域勘察，旧路线已过时，不要重复。".repeat(1800));
            for (int i = 0; i < 80; i++) {
                convo.addUser("Observation " + i + ": " + "An earlier safe survey found stone, grass and ordinary trees. ".repeat(15));
                convo.addAssistant(new AssistantTurn("Survey recorded; old route is not the current objective. ".repeat(8), List.of(), null));
            }
            convo.addUser("Latest observation: still on leaves at (105,70,204). Inventory has 8 oak logs, no stone tools. "
                    + "Next: find a safe descent, then return home. Do not claim the shelter is built.");
        } else convo.preload(log.load(1000));
        int before = CompactSplit.estimateTokens(convo.snapshot(), endpoint);
        var cut = new Compactor("memory-probe", convo, log, () -> endpoint).compaction(true, "").orElseThrow();
        var receipts = new ArrayList<Map<String, Object>>();
        var answers = new ArrayList<ModelOutcome.Answered>();
        boolean limited = false;
        long start = System.nanoTime();
        for (var request : cut.requests()) {
            CancelToken cancel = new CancelToken();
            NumenLlmClient.ChatResult result;
            try {
                result = NumenLlmClient.forEndpoint(endpoint).chatStreaming(request.messages(), request.tools(),
                        request.systemPrompt(), "memory-probe", cancel, null, request.maxOutputTokens(), request.thinking()).get(100, TimeUnit.SECONDS);
            } finally { cancel.cancel(); }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("outputBudget", request.maxOutputTokens()); row.put("finish", result.finishReason());
            row.put("effectiveThinking", endpoint.thinkingPlan().effective(request.thinking()).id());
            row.put("reasoningChars", result.turn().reasoning() == null ? 0 : result.turn().reasoning().length());
            row.put("usage", result.usage()); row.put("summaryChars", result.turn().content().length());
            receipts.add(row);
            limited |= result.outputLimited();
            answers.add(new ModelOutcome.Answered(result.turn(), result.usage()));
        }
        boolean applied = !limited && cut.apply(answers);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("model", model); report.put("protocol", endpoint.api().id());
        report.put("accepted", applied); report.put("outputLimited", limited);
        report.put("historySource", synthetic ? "synthetic" : "authorized_private_copy");
        report.put("beforeEstimatedHistoryTokens", before);
        report.put("afterEstimatedHistoryTokens", CompactSplit.estimateTokens(convo.snapshot(), endpoint));
        report.put("durationMs", (System.nanoTime() - start) / 1_000_000);
        report.put("steps", receipts); report.put("gameFilesModified", false);
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(report);
        Files.writeString(out.resolve("result.json"), json);
        if (applied) Files.writeString(out.resolve("private-summary.txt"), ((ConvoState.Msg.User) convo.snapshot().get(0)).content());
        System.out.println(json);
        if (!applied) throw new IllegalStateException("Candidate summary was not accepted; original memory remains intact");
    }
}
