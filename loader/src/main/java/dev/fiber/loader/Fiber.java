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

package dev.fiber.loader;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.game.GameProvider.BuiltinMod;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.ContactInformationImpl;
import net.fabricmc.loader.impl.util.UrlUtil;

/**
 * Fiber's identity.
 *
 * <p>Fiber is registered as two mods: {@code fabricloader} (reporting the upstream
 * Fabric Loader version it is compatible with, so that the {@code depends} blocks of
 * existing mods keep working) and {@code fiber} (reporting Fiber's own version).
 */
public final class Fiber {
	public static final String NAME = "Fiber";
	public static final String MOD_ID = "fiber";
	/**
	 * Fiber is versioned like the Fabric Loader release it is built from, so Fiber 0.20.1
	 * contains Fabric Loader 0.20.1. Updating the upstream code updates this automatically.
	 */
	public static final String VERSION = FabricLoaderImpl.VERSION;
	/** The upstream Fabric Loader version this build is API compatible with (same as {@link #VERSION}). */
	public static final String FABRIC_COMPAT_VERSION = FabricLoaderImpl.VERSION;

	public static final String HOMEPAGE = "https://github.com/hubileja1/fiber";
	public static final String ISSUES = HOMEPAGE + "/issues";

	private Fiber() { }

	/** Human readable identification, e.g. for logs and crash reports. */
	public static String describe() {
		return NAME + " " + VERSION + " (Fabric Loader compatible)";
	}

	/** Creates the builtin {@code fiber} mod that is exposed next to {@code fabricloader}. */
	public static BuiltinMod createBuiltinMod() {
		Path codeSource = UrlUtil.getCodeSource(Fiber.class);

		ModMetadata metadata = new BuiltinModMetadata.Builder(MOD_ID, VERSION)
				.setName(NAME)
				.setDescription("A mod loader for Minecraft: Java Edition. Runs existing mods unchanged.")
				.setEnvironment(ModEnvironment.UNIVERSAL)
				.addAuthor("The Fiber contributors", Collections.<String, String>emptyMap())
				.addLicense("Apache-2.0")
				.addIcon(128, "assets/fiber/icon.png")
				.setContact(new ContactInformationImpl(contact()))
				.build();

		return new BuiltinMod(Collections.singletonList(codeSource), metadata);
	}

	private static Map<String, String> contact() {
		Map<String, String> map = new HashMap<>();
		map.put("homepage", HOMEPAGE);
		map.put("issues", ISSUES);
		map.put("sources", HOMEPAGE);
		return map;
	}
}
