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

package dev.fiber.client.ui;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Fiber's bundled UI images, loaded from this mod's jar (not from resource packs, which
 * are not available to mods without Fabric API and not loaded yet during the first loading
 * screen). Several sizes exist so they can be drawn 1:1 at any GUI scale.
 */
public final class UiAssets {
	public static final int[] LOGO_SIZES = {48, 64, 96, 128, 160, 192, 256};
	public static final int[] FONT_SIZES = {10, 13, 16, 20, 24, 30, 36};

	private static Tex.Loader loader;
	private static final Map<String, Object> CACHE = new HashMap<>();
	private static final Object FAILED = new Object();

	private UiAssets() { }

	private static boolean vanillaLogoHidden;

	/** Called by the version glue before the first draw. */
	public static synchronized void init(Tex.Loader textureLoader) {
		if (loader == null) loader = textureLoader;
	}

	/**
	 * Replaces the Mojang Studios logo texture of the vanilla loading overlay with a transparent
	 * one, so it does not shine through Fiber's screen while both fade out.
	 */
	public static synchronized void hideVanillaLogo() {
		if (vanillaLogoHidden || loader == null) return;
		vanillaLogoHidden = true;
		byte[] png = read("assets/fiber/ui/transparent.png");

		if (png != null) {
			try {
				loader.loadAs("minecraft", "textures/gui/title/mojangstudios.png", png);
			} catch (RuntimeException e) {
				// the vanilla logo stays; only cosmetic during the fade
			}
		}
	}

	/** Registers an image that is not part of Fiber's jar (e.g. a mod icon); cached by name. */
	public static synchronized Tex external(String name, java.util.function.Supplier<byte[]> png) {
		Object cached = CACHE.get(name);
		if (cached == FAILED) return null;
		if (cached != null) return (Tex) cached;

		Tex tex = null;
		byte[] data = png.get();

		if (data != null && loader != null && Png.size(data) != null) {
			try {
				tex = loader.load(name, data);
			} catch (RuntimeException e) {
				tex = null;
			}
		}

		CACHE.put(name, tex != null ? tex : FAILED);
		return tex;
	}

	public static synchronized Tex logo(int size) {
		return texture("logo-" + size);
	}

	public static synchronized BitmapFont font(int size) {
		String key = "font-" + size;
		Object cached = CACHE.get(key + ".font");
		if (cached == FAILED) return null;
		if (cached != null) return (BitmapFont) cached;

		Tex atlas = texture(key);
		byte[] metrics = read("assets/fiber/ui/" + key + ".txt");
		BitmapFont font = atlas != null && metrics != null ? new BitmapFont(atlas, metrics) : null;
		CACHE.put(key + ".font", font != null ? font : FAILED);
		return font;
	}

	/** Largest available size that is at most {@code wanted} (or the smallest one). */
	public static int pick(int[] sizes, double wanted) {
		int best = sizes[0];

		for (int s : sizes) {
			if (s <= wanted) best = s;
		}

		return best;
	}

	private static Tex texture(String name) {
		Object cached = CACHE.get(name);
		if (cached == FAILED) return null;
		if (cached != null) return (Tex) cached;

		Tex tex = null;
		byte[] png = read("assets/fiber/ui/" + name + ".png");

		if (png != null && loader != null) {
			try {
				tex = loader.load("ui/" + name, png);
			} catch (RuntimeException e) {
				tex = null;
			}
		}

		CACHE.put(name, tex != null ? tex : FAILED);
		return tex;
	}

	static byte[] read(String path) {
		try (InputStream in = UiAssets.class.getClassLoader().getResourceAsStream(path)) {
			if (in == null) return null;
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			byte[] buf = new byte[8192];
			int n;

			while ((n = in.read(buf)) > 0) out.write(buf, 0, n);

			return out.toByteArray();
		} catch (IOException e) {
			return null;
		}
	}
}
