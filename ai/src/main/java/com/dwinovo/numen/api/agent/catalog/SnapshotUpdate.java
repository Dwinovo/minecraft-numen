package com.dwinovo.numen.api.agent.catalog;

import com.dwinovo.numen.api.agent.http.HttpLlmTransport;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * 手动更新随包快照:从 models.dev 拉最新数据,裁剪后写到指定文件;同一次把每家的标志也拉下来,
 * 写进标志目录({@link ProviderLogos#DIR})。只由 Gradle 任务 {@code :ai:updateModelsSnapshot} 调用,普通构建不联网。
 *
 * <p>用法:{@code SnapshotUpdate <快照文件> <标志目录> [代理 host:port]}
 */
public final class SnapshotUpdate {

    private static final String LOGO_URL = "https://models.dev/logos/%s.svg";
    /** models.dev 对没有标志的厂家回一张通用占位图;拿一个必然不存在的 id 取到它,与它相同的就是"没有标志"。 */
    private static final String ABSENT_ID = "numen-no-such-provider";
    private static final int FETCH_ATTEMPTS = 3;

    private SnapshotUpdate() {}

    public static void main(String[] args) throws Exception {
        Path out = Path.of(args[0]);
        Path logos = Path.of(args[1]);
        String proxy = args.length > 2 ? args[2] : "";
        String slim = ModelsDevDownload.slimmed(ModelsDevDownload.API, proxy).join();
        Files.writeString(out, slim, StandardCharsets.UTF_8);
        Map<String, ProviderInfo> providers = ModelsDev.parse(slim);
        System.out.println("wrote " + out + " (" + slim.length() + " chars, " + providers.size() + " providers)");
        int kept = writeLogos(providers.keySet(), logos, proxy);
        System.out.println("wrote " + kept + " logos to " + logos);
    }

    private static int writeLogos(Set<String> providers, Path dir, String proxy) throws Exception {
        HttpClient client = HttpLlmTransport.newClient(proxy);
        String placeholder = fetch(client, ABSENT_ID);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<String>> pending = new ArrayList<>();
            List<String> ids = List.copyOf(providers);
            for (String id : ids) pending.add(pool.submit(() -> fetch(client, id)));
            Files.createDirectories(dir);
            try (Stream<Path> old = Files.list(dir)) {
                for (Path p : (Iterable<Path>) old::iterator) Files.delete(p);
            }
            int kept = 0;
            for (int i = 0; i < ids.size(); i++) {
                String svg = pending.get(i).get();
                if (svg.equals(placeholder) || !ProviderLogos.monochromeMark(svg)) continue;
                Files.writeString(dir.resolve(ids.get(i) + ".svg"), svg, StandardCharsets.UTF_8);
                kept++;
            }
            return kept;
        } finally {
            pool.shutdownNow();
        }
    }

    private static String fetch(HttpClient client, String id) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(LOGO_URL.formatted(id)))
                .timeout(Duration.ofSeconds(40)).GET().build();
        IOException last = null;
        for (int attempt = 0; attempt < FETCH_ATTEMPTS; attempt++) {
            try {
                HttpResponse<String> r = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode() + " from " + request.uri());
                return r.body();
            } catch (IOException e) {
                last = e;
            }
        }
        throw last;
    }
}
