package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.agent.skill.SkillRegistry;
import com.dwinovo.numen.api.client.community.Catalog.Card;
import com.dwinovo.numen.api.client.community.Catalog.Download;
import com.dwinovo.numen.api.client.community.Catalog.File;
import com.dwinovo.numen.api.client.community.Catalog.Kind;
import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.library.Fingerprint;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.compress.utils.SeekableInMemoryByteChannel;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.PACKAGE;

/** 校验交付格式,只交出清单内的原始字节。压缩包的条目名永不直接用作写入路径。 */
final class CommunityPackage {
    private static final int MAX_TOTAL = 2 * 1024 * 1024;
    private static final int MAX_FILE = 256 * 1024;
    private static final int MAX_FILES = 64;

    private CommunityPackage() {}

    static void validate(Card card, Download download) {
        require(card.name().matches("[a-z0-9][a-z0-9_-]{0,62}[a-z0-9]") && card.localId() != null);
        require(download.size() > 0 && hash(download.sha256()));
        if (card.kind() == Kind.PERSONA) {
            require("markdown".equals(download.format()) && download.size() <= PersonaLibrary.MAX_BYTES
                    && download.archiveRoot() == null && download.files() == null);
            return;
        }
        // ZIP 有目录和头部开销,展开后的总量另限。
        require(card.kind() == Kind.SKILL && "zip".equals(download.format()) && download.size() <= MAX_TOTAL * 2
                && (card.name() + "/").equals(download.archiveRoot()) && download.files() != null
                && !download.files().isEmpty() && download.files().size() <= MAX_FILES);
        int total = 0;
        Set<String> seen = new HashSet<>();
        boolean marker = false;
        for (File file : download.files()) {
            require(file != null && file.size() >= 0 && file.size() <= MAX_FILE && hash(file.sha256()));
            total += file.size();
            String path = file.path();
            require(path != null && path.length() <= 200);
            String[] parts = path.split("/", -1);
            require(parts.length <= 8);
            for (String part : parts) require(EntryId.portable(part));
            String lower = path.toLowerCase(Locale.ROOT);
            require(seen.add(lower) && (lower.endsWith(".md") || lower.endsWith(".txt") || lower.endsWith(".lua")));
            marker |= path.equals(SkillRegistry.SKILL_FILENAME);
        }
        require(marker && total <= MAX_TOTAL);
    }

    private static boolean hash(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    static Map<String, byte[]> unpack(Card card, Download download, byte[] bytes) {
        validate(card, download);
        require(bytes.length == download.size() && Fingerprint.sha256(bytes).equals(download.sha256()));
        try {
            if (card.kind() == Kind.PERSONA) {
                require(PersonaLibrary.validText(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()));
                return Map.of(card.fileName(), bytes);
            }
            Map<String, File> expected = new HashMap<>();
            Set<String> directories = new HashSet<>();
            for (File file : download.files()) {
                String path = download.archiveRoot() + file.path();
                expected.put(path, file);
                for (int i = path.indexOf('/'); i >= 0; i = path.indexOf('/', i + 1)) {
                    directories.add(path.substring(0, i + 1));
                }
            }
            Map<String, byte[]> files = new HashMap<>();
            try (ZipFile zip = ZipFile.builder().setSeekableByteChannel(new SeekableInMemoryByteChannel(bytes)).get()) {
                var entries = zip.getEntries();
                while (entries.hasMoreElements()) {
                    ZipArchiveEntry entry = entries.nextElement();
                    // 解压库会按平台转换反斜杠或应用额外的 Unicode 名。清单只认一份 UTF-8 路径。
                    require(Arrays.equals(entry.getRawName(), entry.getName().getBytes(StandardCharsets.UTF_8)));
                    int type = entry.getUnixMode() & 0170000;
                    require(type == 0 || type == (entry.isDirectory() ? 0040000 : 0100000));
                    require(!entry.getGeneralPurposeBit().usesEncryption() && zip.canReadEntryData(entry));
                    require(entry.getMethod() == 0 || entry.getMethod() == 8);
                    if (entry.isDirectory()) {
                        require(directories.remove(entry.getName()) && entry.getSize() == 0);
                        continue;
                    }
                    File file = expected.remove(entry.getName());
                    require(file != null && file.size() == entry.getSize());
                    try (InputStream in = zip.getInputStream(entry)) {
                        byte[] data = in.readNBytes(file.size() + 1);
                        require(data.length == file.size() && Fingerprint.sha256(data).equals(file.sha256()));
                        checkText(data);
                        files.put(file.path(), data);
                    }
                }
            }
            require(expected.isEmpty());
            return files;
        } catch (IOException | IllegalArgumentException badPackage) {
            throw new CommunityFailure(PACKAGE);
        }
    }

    private static void checkText(byte[] bytes) throws IOException {
        var text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes));
        for (int i = 0; i < text.length(); i++) require(text.charAt(i) != 0);
    }

    private static void require(boolean valid) {
        if (!valid) throw new CommunityFailure(PACKAGE);
    }
}
