package com.dwinovo.numen.api.client.community;

import com.dwinovo.numen.api.library.EntryId;
import com.dwinovo.numen.api.persona.PersonaLibrary;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

import java.net.URI;
import java.util.List;
import java.util.UUID;

import static com.dwinovo.numen.api.client.community.CommunityFailure.Reason.INVALID;

/** v1 列表与详情的公开投影。详情沿用卡片,只有详情有交付信息。 */
public final class Catalog {
    private Catalog() {}

    public enum Kind {
        @SerializedName("skill") SKILL,
        @SerializedName("persona") PERSONA,
        @SerializedName("plugin") PLUGIN
    }

    public enum Sort { RECENT, DOWNLOADS, LIKES }

    public record Page(List<Card> items, int page, int pageSize, int total, boolean hasMore) {}

    public record Card(UUID resourceId, Kind kind, String name, String fileName, String title, String summary, String authorUsername,
                       String authorDisplayName, UUID latestVersionId, String version, long downloadCount,
                       long likeCount, String updatedAt, URI webUrl, String delivery) {
        public String author() {
            return authorDisplayName == null || authorDisplayName.isBlank() ? authorUsername : authorDisplayName;
        }

        /** 网站短名只在技能上也是安装名。插件没有本地安装目标。 */
        EntryId localId() {
            return switch (kind) {
                case PERSONA -> PersonaLibrary.fileId(fileName);
                case SKILL -> EntryId.portable(name) ? EntryId.own(name) : null;
                case PLUGIN -> null;
            };
        }

        void validate(JsonObject fields) {
            if (fields.has("fileName") != (kind == Kind.PERSONA)
                    || kind == Kind.PERSONA && localId() == null)
                throw new CommunityFailure(INVALID);
            if (resourceId == null || latestVersionId == null || kind == null || name == null || title == null
                    || summary == null || authorUsername == null || version == null || webUrl == null
                    || !(kind == Kind.PLUGIN ? "link" : "package").equals(delivery)) throw new CommunityFailure(INVALID);
        }
    }

    public record Link(String platform, URI url) {}
    public record File(String path, int size, String sha256) {}
    public record Download(String format, URI url, int size, String sha256, String archiveRoot, List<File> files) {}
    public record Detail(Card card, String license, String notes, List<Link> links, Download download) {
        public boolean needsLinkChoice() { return links.size() > 1; }
    }
    public record Profile(UUID userId, String username, String displayName) {
        public String label() {
            return displayName == null || displayName.isBlank() ? username : displayName;
        }
    }
}
