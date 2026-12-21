package com.dwinovo.numen.plugins.minecraft.tools.command;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** 测试里的"她":一个只有 op 等级与原版注册表的指令来源,没有服务器与世界,补全里的在线玩家名是空的(选择器照常补)。 */
final class TestHer implements SuggestionContext {

    private static HolderLookup.Provider lookups;

    private final PermissionSet permissions;

    TestHer(int level) {
        this.permissions = LevelBasedPermissionSet.forLevel(PermissionLevel.byId(level));
    }

    @Override
    public PermissionSet permissions() {
        return permissions;
    }

    @Override
    public FeatureFlagSet enabledFeatures() {
        return FeatureFlags.REGISTRY.allFlags();
    }

    @Override
    public Collection<String> onlinePlayerNames() {
        return List.of();
    }

    @Override
    public Collection<String> allTeams() {
        return List.of();
    }

    @Override
    public Stream<Identifier> availableSounds() {
        return Stream.empty();
    }

    @Override
    public Stream<Identifier> availablePostEffects() {
        return Stream.empty();
    }

    @Override
    public MinecraftServer server() {
        return null;
    }

    @Override
    public Level level() {
        return null;
    }

    @Override
    public Set<ResourceKey<Level>> levels() {
        return Set.of();
    }

    @Override
    public Entity entity() {
        return null;
    }

    @Override
    public Vec3 position() {
        return Vec3.ZERO;
    }

    @Override
    public synchronized HolderLookup.Provider holderLookups() {
        if (lookups == null) {
            lookups = VanillaRegistries.createWorldLookup();
        }
        return lookups;
    }

    @Override
    public CompletableFuture<Suggestions> suggestObjectiveNames(CommandContext<?> context, SuggestionsBuilder builder) {
        return Suggestions.empty();
    }

    @Override
    public CompletableFuture<Suggestions> customSuggestion(CommandContext<?> context) {
        return Suggestions.empty();
    }

    @Override
    public <E> CompletableFuture<Suggestions> suggestRegistryElements(CommandContext<?> context,
            ResourceKey<? extends Registry<? extends E>> key, ElementSuggestionType elements, SuggestionsBuilder builder,
            Predicate<E> filter) {
        return holderLookups().lookup(key).map(registry -> {
            suggestRegistryElements(registry, elements, builder, filter);
            return builder.buildFuture();
        }).orElseGet(Suggestions::empty);
    }
}
