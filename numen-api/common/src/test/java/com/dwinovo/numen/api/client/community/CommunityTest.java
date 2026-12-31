package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.client.community.Catalog.*;
import com.dwinovo.numen.api.home.Home;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Fingerprint;
import com.dwinovo.numen.api.library.LibraryHub;
import com.dwinovo.numen.api.library.Switches;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.dwinovo.numen.api.store.Io;
import com.dwinovo.numen.oauth.CredentialStore;
import com.dwinovo.numen.oauth.FormCodec;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class CommunityTest {
    @TempDir Path root;
    private LibraryHub libraries;
    private CommunityInstaller installer;
    private HttpServer site, cdn;
    private CommunityApi api;
    private String origin;
    private final Gson gson = new Gson();
    private final Map<String, String> values = new HashMap<>();
    private final CredentialStore credentials = new CredentialStore() {
        public String get(String key) { return values.get(key); }
        public void put(String key, String value) { values.put(key, value); }
        public void remove(String key) { values.remove(key); }
    };
    private final List<Map<String, String>> requests = new CopyOnWriteArrayList<>();
    private final List<String> auth = new CopyOnWriteArrayList<>();
    private final AtomicInteger downloads = new AtomicInteger();
    private volatile String challenge, redirect;
    private volatile int failure;
    private volatile boolean invalidGrant;
    private volatile boolean rejectAlways;
    private Card skill, persona, plugin;
    private volatile java.util.function.UnaryOperator<String> detailResponse = text -> text;
    private volatile String attachment = "attachment; filename*=UTF-8''%E5%B0%8F%E6%BA%AA.md";

    private static byte[] fixture(String name) throws IOException {
        try (var in = CommunityTest.class.getResourceAsStream("/community/" + name)) {
            return in.readAllBytes();
        }
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        respond(ex, status, body.getBytes(StandardCharsets.UTF_8));
    }

    private static void respond(HttpExchange ex, int status, byte[] data) throws IOException {
        try (ex) {
            ex.sendResponseHeaders(status, data.length);
            ex.getResponseBody().write(data);
        }
    }

    private Card publish(String kind) throws IOException {
        String text = new String(fixture(kind + ".json"), StandardCharsets.UTF_8).replace("https://numen.example", origin);
        Card card = gson.fromJson(text, Card.class);
        String path = "/api/v1/resources/" + card.resourceId();
        site.createContext(path, ex -> {
            auth.add("detail:" + ex.getRequestHeaders().getFirst("Authorization"));
            respond(ex, 200, detailResponse.apply(text));
        });
        site.createContext(path + "/versions/" + card.latestVersionId() + "/download", ex -> {
            auth.add("download:" + ex.getRequestHeaders().getFirst("Authorization"));
            int n = downloads.incrementAndGet();
            if (failure != 0 && (failure != 401 || rejectAlways || n == 1)) {
                respond(ex, failure, "{\"error\":{\"code\":\"insufficient_scope\"}}");
            } else if (card.kind() == Kind.SKILL) {
                ex.getResponseHeaders().set("Location", address(cdn) + "/files?signature=temporary");
                respond(ex, 302, "");
            } else {
                ex.getResponseHeaders().set("Content-Disposition", attachment);
                respond(ex, 200, fixture("小溪.md"));
            }
        });
        return card;
    }

    private static String address(HttpServer server) {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @BeforeEach void setUp() throws Exception {
        libraries = LibraryHub.local(new Home(root.resolve("library"), Io.direct(e -> { throw e; })),
                Switches.inMemory(), source -> false);
        installer = new CommunityInstaller(libraries::library, name -> false);
        site = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        cdn = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        origin = address(site);
        api = new CommunityApi(URI.create(origin), URI.create(address(cdn)));
        skill = publish("skill");
        persona = publish("persona");
        plugin = publish("plugin");
        site.createContext("/api/v1/resources", ex -> {
            requests.add(FormCodec.decode(ex.getRequestURI().getRawQuery()));
            auth.add("list:" + ex.getRequestHeaders().getFirst("Authorization"));
            respond(ex, 200, gson.toJson(new Page(List.of(skill, persona, plugin), 2, 24, 27, false)));
        });
        site.createContext("/api/auth/oauth2/token", ex -> {
            requests.add(FormCodec.decode(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            int index = requests.size();
            if (invalidGrant) respond(ex, 400, "{\"error\":\"invalid_grant\"}");
            else respond(ex, 200, """
                    {"access_token":"access%d","token_type":"Bearer","refresh_token":"refresh%d","expires_in":900}
                    """.formatted(index, index));
        });
        site.createContext("/api/v1/me", ex -> {
            auth.add("me:" + ex.getRequestHeaders().getFirst("Authorization"));
            respond(ex, 200, "{\"userId\":\"" + UUID.randomUUID() + "\",\"username\":\"alice\",\"displayName\":null}");
        });
        site.createContext("/api/auth/oauth2/revoke", ex -> {
            requests.add(FormCodec.decode(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            respond(ex, 200, "");
        });
        cdn.createContext("/files", ex -> {
            auth.add("cdn:" + ex.getRequestHeaders().getFirst("Authorization") + ":" + ex.getRequestHeaders().getFirst("Cookie"));
            respond(ex, 200, fixture("fishing-1.0.0.zip"));
        });
        site.start();
        cdn.start();
    }

    @AfterEach void stop() {
        site.stop(0);
        cdn.stop(0);
    }

    private void browser(String url) {
        var query = FormCodec.decode(URI.create(url).getRawQuery());
        assertEquals("numen-minecraft", query.get("client_id"));
        assertEquals(origin + "/api/v1", query.get("resource"));
        assertEquals("profile:read resources:download offline_access", query.get("scope"));
        assertEquals("S256", query.get("code_challenge_method"));
        challenge = query.get("code_challenge");
        redirect = query.get("redirect_uri");
        assertTrue(redirect.matches("http://127.0.0.1:[0-9]+/callback"));
        try (HttpClient client = HttpClient.newHttpClient()) {
            String params = "?code=granted&iss=" + origin + "/api/auth&state=" + query.get("state");
            for (String path : List.of(redirect + "/extra" + params, redirect + params + "wrong", redirect + params)) {
                var req = HttpRequest.newBuilder(URI.create(path)).build();
                assertEquals(path.equals(redirect + params) ? 200 : 400, client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode());
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private CommunityAccount account() {
        return new CommunityAccount(api, credentials, "instance", this::browser);
    }

    @Test void anonymousSearchAndExternalLinksNeverNeedAnAccount() {
        var page = api.list(null, " 河边 ", Sort.LIKES, 2);
        assertEquals(3, page.items().size());
        assertEquals(Map.of("q", "河边", "sort", "likes", "page", "2", "pageSize", "24"), requests.getFirst());
        var detail = api.detail(plugin.resourceId());
        assertNull(detail.download());
        assertEquals("github.com", detail.links().getFirst().url().getHost());
        account().restore();
        assertEquals(List.of("list:null", "detail:null"), auth);
        assertTrue(values.isEmpty());
    }

    @Test void cardFileNamesAgreeWithTheWebsiteCorpus() throws Exception {
        var cases = gson.fromJson(new String(fixture("persona-file-names.json"), StandardCharsets.UTF_8), JsonObject.class);
        for (var group : cases.entrySet()) {
            for (var test : group.getValue().getAsJsonArray()) {
                String file = test.getAsString();
                var fields = gson.toJsonTree(persona).getAsJsonObject();
                fields.addProperty("fileName", file);
                Card card = gson.fromJson(fields, Card.class);
                if ("valid".equals(group.getKey())) {
                    card.validate(fields);
                    assertEquals(EntryId.own(file.substring(0, file.length() - 3)), card.localId());
                } else {
                    assertNull(card.localId(), file);
                    assertThrows(CommunityFailure.class, () -> card.validate(fields), file);
                }
            }
        }
        assertNull(PersonaLibrary.fileId("\ud800.md"));
        assertEquals(EntryId.own("A%2FB.md"), PersonaLibrary.fileId("A%2FB.md.md"));
    }

    @Test void rejectsMissingOrMisplacedNamesAndInconsistentSnapshots() {
        Card listed = api.list(null, "", Sort.RECENT, 2).items().get(1);
        assertEquals("小溪.md", listed.fileName());
        assertEquals("river-guide", listed.name());
        assertEquals("河畔向导", listed.title());
        detailResponse = text -> text.replace("fileName", "missing");
        assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> api.detail(listed)).reason);
        detailResponse = text -> text.replace("小溪.md", "别名.md");
        assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> api.resolve(listed)).reason);
        detailResponse = text -> text.replaceFirst("\\{", "{\"fileName\":null,");
        for (Card other : List.of(skill, plugin))
            assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> api.detail(other)).reason);
        detailResponse = text -> text.replaceFirst("\"download\": \\{", "\"download\": {\"fileName\":\"小溪.md\",");
        assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> api.detail(listed)).reason);
        assertEquals(0, downloads.get());
    }

    @Test void aNewVersionChangesTheDetailTargetButCannotRedirectAnAuthorizationInProgress() throws Exception {
        var selected = api.resolve(persona);
        String next = UUID.randomUUID().toString();
        var account = new CommunityAccount(api, credentials, "instance", url -> {
            detailResponse = text -> text.replace(persona.latestVersionId().toString(), next).replace("小溪.md", "新名.md");
            browser(url);
        });
        installer.install(selected, account.download(selected));
        assertArrayEquals(fixture("小溪.md"), Files.readAllBytes(root.resolve("library/persona/小溪.md")));
        var occupied = installer.localEntries(List.of(persona));
        assertTrue(occupied.test(persona));
        var current = api.detail(persona);
        assertEquals(next, current.card().latestVersionId().toString());
        assertEquals("新名.md", current.card().fileName());
        assertFalse(occupied.test(current.card()));
        assertEquals(UNAVAILABLE, assertThrows(CommunityFailure.class, () -> api.resolve(persona)).reason);
        assertEquals(1, downloads.get());
    }

    @Test void dispositionConfirmsTheOriginalUtf8BytesExactlyOnce() {
        String prefix = "attachment; filename*=UTF-8''";
        CommunityApi.checkAttachment(List.of(prefix + "A+B%20%252F%20%27%28%29.md"), "A+B %2F '().md");
        for (List<String> values : List.of(List.<String>of(), List.of(prefix + "A.md", prefix + "A.md"),
                List.of(prefix + "%FF.md"), List.of(prefix + "%ZZ.md"), List.of(prefix + "%"),
                List.of(prefix + "a.md"), List.of("attachment; filename=A.md"), List.of(prefix + "A.md; filename=B.md")))
            assertThrows(CommunityFailure.class, () -> CommunityApi.checkAttachment(values, "A.md"));
        attachment = prefix + "river-guide.md";
        assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> account().download(api.resolve(persona))).reason);
        assertFalse(Files.exists(root.resolve("library")));
    }

    private Detail markdown(Card card, byte[] bytes) {
        var d = api.detail(persona.resourceId()).download();
        var download = new Download("markdown", d.url(), bytes.length, Fingerprint.sha256(bytes), null, null);
        return new Detail(card, "CC0", "", List.of(), download);
    }

    @Test void preservesLegacyFilesAndAllMarkdownBytesAndConflictsAcrossDifferentSlugs() throws Exception {
        Path dir = Files.createDirectories(root.resolve("library/persona"));
        Path legacy = Files.writeString(dir.resolve("river-guide.md"), "---\nname: 旧\n---\n旧正文\n");
        String body = "\uFEFF  ---\r\nname: ignored\r\n---\r\n  " + "人".repeat(5000) + "  \r\n\r\n";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        var other = gson.fromJson(gson.toJson(persona).replace("river-guide", "con")
                .replace(persona.resourceId().toString(), UUID.randomUUID().toString()), Card.class);
        installer.install(markdown(other, bytes), bytes);
        var personas = new PersonaLibrary(libraries.library(PersonaLibrary.KIND));
        assertEquals(body, personas.get("小溪").text());
        assertEquals("river-guide", personas.get("river-guide").name());
        assertEquals("---\nname: 旧\n---\n旧正文\n", Files.readString(legacy));
        assertTrue(installer.localEntries(List.of(persona)).test(persona));
        var detail = api.detail(persona);
        assertEquals(CONFLICT, assertThrows(CommunityFailure.class, () -> installer.install(detail, fixture("小溪.md"))).reason);
        assertArrayEquals(bytes, Files.readAllBytes(dir.resolve("小溪.md")));
        assertFalse(Files.exists(dir.resolve("小溪_2.md")));
    }

    @Test void checksMarkdownBytesBeforePublishing() throws Exception {
        for (String value : List.of("", "\uFEFF \r\n", "\u00A0\u0085", "a\0b", "雪".repeat(10923))) {
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> installer.install(markdown(persona, bytes), bytes)).reason);
        }
        byte[] invalid = {(byte) 0xc0, (byte) 0x80};
        assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> installer.install(markdown(persona, invalid), invalid)).reason);
        assertFalse(Files.exists(root.resolve("library")));
        byte[] limit = "x".repeat(32768).getBytes(StandardCharsets.UTF_8);
        installer.install(markdown(persona, limit), limit);
        assertArrayEquals(limit, Files.readAllBytes(root.resolve("library/persona/小溪.md")));
    }

    @Test void directActionRequiresTheVersionSeenInTheListing() {
        assertEquals(skill, api.resolve(skill).card());
        var stale = gson.fromJson(gson.toJson(skill).replace(skill.latestVersionId().toString(),
                UUID.randomUUID().toString()), Card.class);
        assertEquals(UNAVAILABLE, assertThrows(CommunityFailure.class, () -> api.resolve(stale)).reason);
        assertEquals(0, downloads.get());
        assertTrue(values.isEmpty());
    }

    @Test void localIndicatorTracksThePlayersShelfRegardlessOfWhereTheEntryCameFrom() throws Exception {
        var library = libraries.library(PersonaLibrary.KIND);
        var file = library.shelf().dir().resolve(persona.fileName());
        var occupied = installer.localEntries(List.of(persona, plugin));
        assertFalse(occupied.test(persona));
        Files.createDirectories(file.getParent());
        Files.writeString(file, "My persona");
        library.reload();
        assertTrue(occupied.test(persona));
        assertFalse(occupied.test(plugin));
        Files.delete(file);
        library.reload();
        assertFalse(occupied.test(persona));
    }

    @Test void firstClickResumesTheSelectedPackageThenRestartRotatesAndLogoutRevokes() throws Exception {
        var selected = api.detail(skill.resourceId());
        var first = account();
        installer.install(selected, first.download(selected));
        assertTrue(installer.localEntries(List.of(skill)).test(skill));
        var grant = requests.getFirst();
        assertEquals("authorization_code", grant.get("grant_type"));
        assertEquals(redirect, grant.get("redirect_uri"));
        assertEquals(challenge, Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest
                .getInstance("SHA-256").digest(grant.get("code_verifier").getBytes(StandardCharsets.US_ASCII))));
        assertEquals(List.of("detail:null", "me:Bearer access1", "download:Bearer access1", "cdn:null:null"), auth);
        assertEquals(Map.of("instance", "refresh1"), values);
        var library = libraries.library(SkillRegistry.KIND);
        var registry = SkillRegistry.of(library, () -> List.of(EntryId.own(skill.name())));
        assertTrue(registry.get("fishing").isPresent());
        assertTrue(Files.readString(library.shelf().dir().resolve("fishing/references/pond.md")).contains("岸边"));
        var restarted = account();
        restarted.restore();
        assertEquals("alice", restarted.profile().label());
        assertEquals("refresh1", requests.get(1).get("refresh_token"));
        assertEquals(origin + "/api/v1", requests.get(1).get("resource"));
        assertEquals("refresh2", values.get("instance"));
        var other = api.detail(persona.resourceId());
        installer.install(other, restarted.download(other));
        var personas = libraries.library(PersonaLibrary.KIND);
        assertEquals("小溪", new PersonaLibrary(personas).get("小溪").name());
        assertArrayEquals(fixture("小溪.md"), Files.readAllBytes(personas.shelf().dir().resolve("小溪.md")));
        assertTrue(restarted.logout());
        assertEquals("refresh2", requests.getLast().get("token"));
        assertTrue(values.isEmpty());
    }

    @Test void concurrentRestoreAndExpiredAccessRefreshOnlyOnceEach() throws Exception {
        values.put("instance", "saved");
        var account = account();
        try (var exec = Executors.newFixedThreadPool(2)) {
            var a = exec.submit(account::restore);
            var b = exec.submit(account::restore);
            a.get();
            b.get();
        }
        assertEquals(1, requests.size());
        failure = 401;
        account.download(api.detail(persona.resourceId()));
        assertEquals(2, downloads.get());
        assertEquals(2, requests.size());
        failure = 403;
        assertEquals(SCOPE, assertThrows(CommunityFailure.class, () -> account.download(api.detail(persona.resourceId()))).reason);
        assertEquals(2, requests.size());
        invalidGrant = true;
        assertEquals(LOGIN, assertThrows(CommunityFailure.class, () -> account().restore()).reason);
        assertTrue(values.isEmpty());
    }

    @Test void offlineKeepsSavedGrantUntilExplicitLogout() {
        values.put("instance", "saved");
        var account = account();
        site.stop(0);
        assertEquals(OFFLINE, assertThrows(CommunityFailure.class, account::restore).reason);
        assertEquals("saved", values.get("instance"));
        assertFalse(account.logout());
        assertTrue(values.isEmpty());
    }

    @Test void untrustedFileOriginIsNeverFollowed() {
        CommunityApi other = new CommunityApi(URI.create(origin), URI.create("https://files.invalid"));
        var detail = other.detail(skill.resourceId());
        assertEquals(INVALID, assertThrows(CommunityFailure.class, () -> other.download(detail, "test")).reason);
        assertEquals(List.of("detail:null", "download:Bearer test"), auth);
    }

    @Test void refusesHandwrittenCallsAndExistingFilesWithoutChangingThem() throws Exception {
        var original = libraries.library(SkillRegistry.KIND).shelf().dir().resolve("private/SKILL.md");
        Files.createDirectories(original.getParent());
        String own = "---\nname: Fishing\ndescription: mine\n---\nKeep";
        Files.writeString(original, own);
        var selected = api.detail(skill.resourceId());
        byte[] zip = fixture("fishing-1.0.0.zip");
        var skillConflict = assertThrows(CommunityFailure.class, () -> installer.install(selected, zip));
        assertEquals(CONFLICT, skillConflict.reason);
        assertEquals(original.getParent(), skillConflict.conflict);
        assertEquals("", skillConflict.detail);
        assertEquals(own, Files.readString(original));
        assertFalse(Files.exists(original.getParent().resolveSibling("fishing")));
        var other = api.detail(persona.resourceId());
        byte[] md = fixture("小溪.md");
        installer.install(other, md);
        Path local = root.resolve("library/persona/小溪.md");
        Files.writeString(local, "mine");
        var personaConflict = assertThrows(CommunityFailure.class, () -> installer.install(other, md));
        assertEquals(CONFLICT, personaConflict.reason);
        assertEquals(local, personaConflict.conflict);
        assertEquals("", personaConflict.detail);
        assertEquals("mine", Files.readString(local));
    }

    @Test void rejectsDamagedWrongRootTraversalLinksAndBadManifestBeforePublishing() throws Exception {
        var selected = api.detail(skill.resourceId());
        byte[] zip = fixture("fishing-1.0.0.zip");
        zip[10] ^= 1;
        assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> installer.install(selected, zip)).reason);
        for (String path : List.of("other/SKILL.md", "fishing/../SKILL.md", "fishing/SKILL.md")) {
            var out = new ByteArrayOutputStream();
            byte[] bytes = "---\nname: fishing\ndescription: ok\n---\nBody".getBytes(StandardCharsets.UTF_8);
            try (var archive = new ZipArchiveOutputStream(out)) {
                var entry = new ZipArchiveEntry(path);
                if (path.equals("fishing/SKILL.md")) entry.setUnixMode(0120777);
                archive.putArchiveEntry(entry);
                archive.write(bytes);
                archive.closeArchiveEntry();
            }
            byte[] custom = out.toByteArray();
            var file = new Catalog.File("SKILL.md", bytes.length, Fingerprint.sha256(bytes));
            var download = new Download("zip", selected.download().url(), custom.length, Fingerprint.sha256(custom),
                    "fishing/", List.of(file));
            var detail = new Detail(skill, "", "", List.of(), download);
            assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> installer.install(detail, custom)).reason);
        }
        assertFalse(Files.exists(root.resolve("library/skills/fishing")));
    }

    @Test void denialCancellationAndUnavailableSecureStoreLeaveNoLocalSecret() {
        var denied = new CommunityAccount(api, credentials, "instance", url -> {
            var query = FormCodec.decode(URI.create(url).getRawQuery());
            String back = query.get("redirect_uri") + "?error=access_denied&state=" + query.get("state");
            try (var stream = URI.create(back).toURL().openStream()) {
                stream.readAllBytes();
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals(DENIED, assertThrows(CommunityFailure.class, denied::login).reason);
        assertFalse(denied.authorizing());
        var cancelled = new CommunityAccount[1];
        cancelled[0] = new CommunityAccount(api, credentials, "instance", url -> cancelled[0].cancel());
        assertEquals(DENIED, assertThrows(CommunityFailure.class, cancelled[0]::login).reason);
        assertTrue(requests.isEmpty());
        assertTrue(values.isEmpty());
        var locked = new CredentialStore() {
            public String get(String key) { throw new IllegalStateException(); }
            public void put(String key, String value) { throw new IllegalStateException(); }
            public void remove(String key) { throw new IllegalStateException(); }
        };
        var session = new CommunityAccount(api, locked, "instance", this::browser);
        session.login();
        assertTrue(session.sessionOnly());
        assertEquals("alice", session.profile().label());
        assertTrue(session.logout());
        assertFalse(session.hasSession());
    }

    @Test void repeatedUnauthorizedStopsAndRateLimitingHonorsTheCooldown() {
        var account = account();
        var detail = api.detail(persona.resourceId());
        failure = 401;
        rejectAlways = true;
        assertEquals(LOGIN, assertThrows(CommunityFailure.class, () -> account.download(detail)).reason);
        assertEquals(2, downloads.get());
        assertEquals(2, requests.size());
        failure = 429;
        assertEquals(LIMIT, assertThrows(CommunityFailure.class, () -> account.download(detail)).reason);
        assertEquals(LIMIT, assertThrows(CommunityFailure.class, () -> account.download(detail)).reason);
        assertEquals(3, downloads.get());
    }

    @Test void duplicateInstallCannotOverwriteACompletedInstall() throws Exception {
        var detail = api.detail(skill.resourceId());
        byte[] zip = fixture("fishing-1.0.0.zip");
        java.util.concurrent.Callable<Boolean> click = () -> {
            try {
                installer.install(detail, zip);
                return true;
            } catch (CommunityFailure conflict) {
                assertEquals(CONFLICT, conflict.reason);
                assertEquals(root.resolve("library/skills/fishing"), conflict.conflict);
                return false;
            }
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var a = pool.submit(click);
            var b = pool.submit(click);
            assertNotEquals(a.get(), b.get());
        }
        assertTrue(Files.isRegularFile(root.resolve("library/skills/fishing/SKILL.md")));
        try (var children = Files.list(root)) {
            assertEquals(List.of(root.resolve("library")), children.toList());
        }
    }

    @Test void validatesNamesLimitsManifestAndExactContentBeforeWriting() throws Exception {
        var selected = api.detail(skill.resourceId());
        var d = selected.download();
        var zip = fixture("fishing-1.0.0.zip");
        var marker = d.files().getFirst();
        var reserved = new CommunityInstaller(libraries::library, name -> true);
        assertEquals(COMMAND, assertThrows(CommunityFailure.class, () -> reserved.install(selected, zip)).reason);
        for (String path : List.of("/dir/a.txt", "Dir/../SKILL.md", "a\\x.md", "a.exe", "NUL.txt",
                "skill.md", ".private/refs.md", "a/b/c/d/e/f/g/h/i.md", "x".repeat(201) + ".md")) {
            var bad = new Catalog.File(path, 1, marker.sha256());
            var invalid = new Download("zip", d.url(), zip.length, d.sha256(), d.archiveRoot(), List.of(marker, bad));
            assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> CommunityPackage.validate(skill, invalid)).reason);
        }
        for (var file : List.of(new Catalog.File(marker.path(), marker.size(), "0".repeat(64)),
                new Catalog.File(marker.path(), 262145, marker.sha256()),
                new Catalog.File(marker.path(), marker.size() - 1, marker.sha256()))) {
            var invalid = new Download("zip", d.url(), zip.length, d.sha256(), d.archiveRoot(), List.of(file, d.files().getLast()));
            assertEquals(PACKAGE, assertThrows(CommunityFailure.class, () -> CommunityPackage.unpack(skill, invalid, zip)).reason);
        }
        assertFalse(Files.exists(root.resolve("library")));
    }
}
