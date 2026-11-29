/*
 * Copyright 2026 The Fiber contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package dev.fiber.client.mc;

import java.util.HashMap;
import java.util.Map;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.minecraft.client.gui.screens.Screen;

/**
 * Config screens declared by mods through the Mod Menu API ("modmenu" entrypoint), with
 * Mod Menu's priority rules: a mod's own factory wins over one provided by another mod.
 */
public final class ConfigScreens {
	private static Map<String, ConfigScreenFactory<?>> factories;

	private ConfigScreens() { }

	/** True if the real Mod Menu is installed; Fiber's list and buttons then stay out of the way. */
	public static boolean realModMenuInstalled() {
		return FabricLoader.getInstance().getModContainer("modmenu").map(c -> c.getMetadata().getId().equals("modmenu")).orElse(false);
	}

	private static synchronized Map<String, ConfigScreenFactory<?>> factories() {
		if (factories != null) return factories;
		Map<String, ConfigScreenFactory<?>> own = new HashMap<>();
		Map<String, ConfigScreenFactory<?>> provided = new HashMap<>();

		for (EntrypointContainer<ModMenuApi> c : FabricLoader.getInstance().getEntrypointContainers("modmenu", ModMenuApi.class)) {
			String modId = c.getProvider().getMetadata().getId();

			try {
				ModMenuApi api = c.getEntrypoint();
				own.put(modId, api.getModConfigScreenFactory());
				provided.putAll(api.getProvidedConfigScreenFactories());
			} catch (Throwable t) {
				System.err.println("Fiber: Mod Menu integration of " + modId + " failed: " + t);
			}
		}

		Map<String, ConfigScreenFactory<?>> merged = new HashMap<>(provided);
		merged.putAll(own);
		factories = merged;
		return merged;
	}

	public static boolean has(String modId) {
		return factories().containsKey(modId);
	}

	/** The mod's config screen, or null (factories may return null when they have none). */
	public static Screen create(String modId, Screen parent) {
		ConfigScreenFactory<?> f = factories().get(modId);
		if (f == null) return null;

		try {
			return f.create(parent);
		} catch (Throwable t) {
			System.err.println("Fiber: config screen of " + modId + " failed: " + t);
			return null;
		}
	}
}
