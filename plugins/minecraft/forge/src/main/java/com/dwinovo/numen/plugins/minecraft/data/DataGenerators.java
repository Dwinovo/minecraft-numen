package com.dwinovo.numen.plugins.minecraft.data;

import com.dwinovo.numen.plugins.minecraft.Constants;
import net.minecraft.data.DataGenerator;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Forge data-generation entry point for Numen. Auto-registered via {@link Mod.EventBusSubscriber};
 * GatherDataEvent is a mod-bus event.
 * Emits Numen's tags (Numen API generates its own GUI language separately).
 */
@Mod.EventBusSubscriber(modid = Constants.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class DataGenerators {

    private DataGenerators() {}

    @SubscribeEvent
    public static void gatherData(GatherDataEvent event) {
        DataGenerator generator = event.getGenerator();
        generator.addProvider(event.includeServer(), new ModItemTagsProvider(generator.getPackOutput(),
                event.getLookupProvider(), event.getExistingFileHelper()));
    }
}
