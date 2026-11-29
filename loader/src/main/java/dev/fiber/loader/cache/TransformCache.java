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

package dev.fiber.loader.cache;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import dev.fiber.loader.Fiber;

import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Connects the {@link ClassCache} to the loader. Disabled with {@code -Dfiber.classCache=false}
 * and always in development environments.
 *
 * <p>Safety net: if a launch that used cached classes does not finish starting up, or writes a
 * crash report, caching is switched off for that exact set of mods and configuration
 * (it comes back automatically when mods or configs change). One problematic launch is
 * therefore never repeated because of the cache.
 */
public final class TransformCache {
	public static final String PROPERTY = "fiber.classCache";
	private static volatile ClassCache cache;
	private static volatile boolean usedThisLaunch;
	private static Path dir;

	private TransformCache() { }

	/** Called once the mod set is final, before game classes are transformed. */
	public static void init(FabricLoaderImpl loader) {
		if (!enabled(loader)) return;
		long start = System.nanoTime();

		try {
			String fingerprint = Fingerprint.compute(loader, Fiber.VERSION);

			if (fingerprint == null) {
				Log.info(LogCategory.GENERAL, "Class cache disabled: mods are loaded from folders");
				return;
			}

			dir = loader.getGameDir().resolve(".fiber");
			Path disabled = dir.resolve("class-cache.disabled");
			Path running = dir.resolve("class-cache.launch");

			if (Files.isRegularFile(running) && read(running).equals(fingerprint)) {
				// A launch that used cached classes did not reach the end of startup or crashed before exit.
				disable(fingerprint, "the previous launch that used it did not end normally");
				Files.deleteIfExists(running);
			}

			if (Files.isRegularFile(disabled) && read(disabled).contains(fingerprint)) {
				Log.info(LogCategory.GENERAL, "Class cache is switched off for this set of mods (after a failed launch)");
				return;
			}

			ClassCache c = new ClassCache(dir.resolve("class-cache.bin"), fingerprint);
			c.onFirstHit(() -> {
				usedThisLaunch = true;
				write(running, fingerprint);
			});
			cache = c;
			c.preload(); // read in parallel with the rest of startup
			Runtime.getRuntime().addShutdownHook(new Thread(c::save, "Fiber class cache"));
		} catch (Exception e) {
			Log.warn(LogCategory.GENERAL, "Class cache disabled: %s", e);
		} finally {
			dev.fiber.loader.diagnostics.StartupProfiler.recordPhase("Class cache check", System.nanoTime() - start);
		}
	}

	static boolean enabled(FabricLoaderImpl loader) {
		return !loader.isDevelopmentEnvironment() && !"false".equalsIgnoreCase(System.getProperty(PROPERTY, "true"));
	}

	/** The active cache, or null. */
	public static ClassCache get() {
		return cache;
	}

	/** True if cached classes were used in this launch. */
	public static boolean usedThisLaunch() {
		return usedThisLaunch;
	}

	/** Startup is complete: persist what was transformed so far without waiting for exit. */
	public static void startupFinished() {
		ClassCache c = cache;
		if (c == null) return;

		try {
			Files.deleteIfExists(dir.resolve("class-cache.launch"));
		} catch (IOException e) {
			// harmless: only means the next launch checks once more
		}

		Log.info(LogCategory.GENERAL, "Class cache: %d classes reused, %d not cacheable (depend on runtime-generated classes)", c.hits(), c.skipped());
		Thread t = new Thread(c::save, "Fiber class cache writer");
		t.setDaemon(true);
		t.start();
	}

	/** A crash happened in a launch that used cached classes: switch the cache off for this mod set. */
	public static void crashed() {
		ClassCache c = cache;
		if (c == null || !usedThisLaunch) return;
		disable(c.fingerprint(), "a crash happened while it was in use");
		c.discard();
		cache = null;
	}

	private static void disable(String fingerprint, String reason) {
		try {
			Files.createDirectories(dir);
			Path disabled = dir.resolve("class-cache.disabled");
			String existing = Files.isRegularFile(disabled) ? read(disabled) : "";
			write(disabled, existing + fingerprint + "\n");
			Files.deleteIfExists(dir.resolve("class-cache.bin"));
		} catch (IOException e) {
			// best effort
		}

		Log.warn(LogCategory.GENERAL, "Class cache switched off for this set of mods because %s. "
				+ "It turns on again when mods or configs change.", reason);
	}

	private static String read(Path p) throws IOException {
		return new String(Files.readAllBytes(p), StandardCharsets.UTF_8).trim();
	}

	private static void write(Path p, String s) {
		try {
			Files.createDirectories(p.getParent());
			Files.write(p, s.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			// best effort
		}
	}
}
