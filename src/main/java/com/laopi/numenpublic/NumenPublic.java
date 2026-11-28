package com.laopi.numenpublic;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class NumenPublic implements ModInitializer {
	public static final String MOD_ID = "numen_public";
	public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOG.info("[numen-public] loaded");
	}
}
