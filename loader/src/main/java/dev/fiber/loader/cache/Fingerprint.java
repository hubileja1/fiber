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
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Properties;
import java.util.stream.Stream;

import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.ModContainerImpl;

/**
 * Identifies everything that can change how classes are transformed. Two launches with the
 * same fingerprint transform every class the same way, so the cached result can be reused.
 */
public final class Fingerprint {
	/** Config files larger than this are ignored (mods keep data, not settings, in such files). */
	private static final long MAX_CONFIG_FILE = 1L << 20;

	private Fingerprint() { }

	/** @return the fingerprint, or null if this setup must not be cached (e.g. mods loaded from folders) */
	public static String compute(FabricLoaderImpl loader, String fiberVersion) throws IOException {
		MessageDigest digest = sha256();
		line(digest, "fiber " + fiberVersion);
		line(digest, "java " + System.getProperty("java.version"));
		line(digest, "env " + loader.getEnvironmentType());

		List<ModContainerImpl> mods = new ArrayList<>(loader.getModsInternal());
		mods.sort((a, b) -> a.getMetadata().getId().compareTo(b.getMetadata().getId()));

		for (ModContainerImpl mod : mods) {
			line(digest, "mod " + mod.getMetadata().getId() + " " + mod.getMetadata().getVersion().getFriendlyString());
			boolean builtin = mod.getMetadata().getType().equals("builtin");

			for (Path p : mod.getCodeSourcePaths()) {
				if (Files.isRegularFile(p)) {
					line(digest, "jar " + p.toAbsolutePath() + " " + Files.size(p) + " " + Files.getLastModifiedTime(p).toMillis());
				} else if (!builtin) {
					return null; // a mod loaded from a folder (development): its classes can change at any time
				}
			}
		}

		Path config = loader.getConfigDir();

		if (Files.isDirectory(config)) {
			List<Path> files = new ArrayList<>();

			try (Stream<Path> walk = Files.walk(config, 6)) {
				walk.filter(Files::isRegularFile).forEach(files::add);
			}

			Collections.sort(files);

			for (Path f : files) {
				long size = Files.size(f);
				if (size > MAX_CONFIG_FILE) continue;
				// contents, not timestamps: many mods rewrite unchanged configs on every launch
				line(digest, "config " + config.relativize(f).toString().replace('\\', '/') + " " + hex(sha256().digest(settingsOf(f))));
			}
		}

		Properties props = System.getProperties();
		List<String> keys = new ArrayList<>();

		for (String k : props.stringPropertyNames()) {
			if (k.startsWith("fabric.") || k.startsWith("fiber.") || k.startsWith("mixin.")) keys.add(k);
		}

		Collections.sort(keys);

		for (String k : keys) line(digest, "prop " + k + "=" + props.getProperty(k));

		return hex(digest.digest());
	}

	/**
	 * The bytes that can carry settings. For .properties files comment lines are dropped:
	 * java.util.Properties.store writes the current date as a comment on every save.
	 */
	static byte[] settingsOf(Path file) throws IOException {
		byte[] bytes = Files.readAllBytes(file);
		if (!file.getFileName().toString().endsWith(".properties")) return bytes;

		StringBuilder sb = new StringBuilder();

		for (String l : new String(bytes, StandardCharsets.ISO_8859_1).split("\r?\n")) {
			String t = l.trim();
			if (t.startsWith("#") || t.startsWith("!")) continue;
			sb.append(l).append('\n');
		}

		return sb.toString().getBytes(StandardCharsets.ISO_8859_1);
	}

	private static void line(MessageDigest d, String s) {
		d.update((s + "\n").getBytes(StandardCharsets.UTF_8));
	}

	static MessageDigest sha256() {
		try {
			return MessageDigest.getInstance("SHA-256");
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	static String hex(byte[] bytes) {
		StringBuilder sb = new StringBuilder();

		for (byte b : bytes) sb.append(String.format("%02x", b));

		return sb.toString();
	}
}
