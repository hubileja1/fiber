/*
 * Reimplementation of the Mod Menu API for compatibility (com.terraformersmc.modmenu.api).
 * Original: Mod Menu, Copyright (c) 2018-2026 TerraformersMC and contributors, MIT License,
 * https://github.com/TerraformersMC/ModMenu. Signatures match Mod Menu so existing mods
 * that implement ModMenuApi work with Fiber's built-in mod list. When the real Mod Menu
 * is installed, this copy is not loaded.
 */

package com.terraformersmc.modmenu.api;

import java.util.Map;
import java.util.function.Consumer;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public interface ModMenuApi {
	/** Fiber: opens Fiber's mod list. */
	static Screen createModsScreen(Screen previous) {
		try {
			return (Screen) Class.forName("dev.fiber.client.mc.FiberModsScreen").getConstructor(Screen.class).newInstance(previous);
		} catch (ReflectiveOperationException e) {
			throw new IllegalStateException("Fiber's mod list is not available on this Minecraft version", e);
		}
	}

	static Component createModsButtonText() {
		return Component.literal("Mods");
	}

	default ConfigScreenFactory<?> getModConfigScreenFactory() {
		return parent -> null;
	}

	default UpdateChecker getUpdateChecker() {
		return null;
	}

	default Map<String, ConfigScreenFactory<?>> getProvidedConfigScreenFactories() {
		return Map.of();
	}

	default Map<String, UpdateChecker> getProvidedUpdateCheckers() {
		return Map.of();
	}

	default void attachModpackBadges(Consumer<String> consumer) {
	}
}
