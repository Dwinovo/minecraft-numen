package com.dwinovo.numen.api.data;

import net.minecraft.data.PackOutput;
import net.neoforged.neoforge.common.data.LanguageProvider;

/**
 * NeoForge-side translation provider. Mirrors {@code FabricModLanguageProvider}
 * — both delegate to the shared {@link ModLanguageData} catalogue.
 */
public final class ModLanguageProvider extends LanguageProvider {

    private final String locale;

    public ModLanguageProvider(PackOutput output, String locale) {
        super(output, locale);
        this.locale = locale;
    }

    @Override
    protected void addTranslations() {
        ModLanguageData.addTranslations(locale, this::add);
    }
}
