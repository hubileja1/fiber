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

package dev.fiber.installer;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import mjson.Json;

import net.fabricmc.installer.util.HttpClient;
import net.fabricmc.installer.util.Utils;

/**
 * The Minecraft versions Fiber can be installed on, read from Mojang's version manifest.
 *
 * <p>The supported range starts at {@link #FIRST_VERSION} and is open-ended: every version
 * Mojang released after it (by release time) is offered, so new versions appear without
 * an installer update. Mojang's manifest labels pre-releases, release candidates and
 * snapshots all as {@code "snapshot"}; {@link Kind} tells them apart by their id.
 */
public final class MinecraftVersions {
	public static final String FIRST_VERSION = "1.21.4";
	public static final String MANIFEST_URL = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";

	private static final Pattern PRE_RELEASE = Pattern.compile(".+-pre-?\\d+|.+ Pre-Release \\d+");
	private static final Pattern RELEASE_CANDIDATE = Pattern.compile(".+-rc-?\\d+|.+ Release Candidate \\d+");

	public enum Kind {
		RELEASE, PRE_RELEASE, RELEASE_CANDIDATE, SNAPSHOT;

		public boolean isStable() {
			return this == RELEASE;
		}
	}

	public static final class Version {
		public final String id;
		public final Kind kind;
		/** ISO-8601 release time as given by Mojang; sorts chronologically as a string within one offset. */
		public final String releaseTime;
		/** URL of the version's own JSON (Mojang), or null for locally discovered versions. */
		public final String url;

		Version(String id, Kind kind, String releaseTime, String url) {
			this.id = id;
			this.kind = kind;
			this.releaseTime = releaseTime;
			this.url = url;
		}

		@Override
		public String toString() {
			return id;
		}
	}

	private final List<Version> versions;
	private final boolean offline;

	private MinecraftVersions(List<Version> versions, boolean offline) {
		this.versions = Collections.unmodifiableList(versions);
		this.offline = offline;
	}

	/** All supported versions, newest first. */
	public List<Version> all() {
		return versions;
	}

	/** Supported versions, newest first; non-releases only when {@code includeSnapshots}. */
	public List<Version> list(boolean includeSnapshots) {
		List<Version> ret = new ArrayList<>();

		for (Version v : versions) {
			if (includeSnapshots || v.kind.isStable()) ret.add(v);
		}

		return ret;
	}

	public Version find(String id) {
		for (Version v : versions) {
			if (v.id.equals(id)) return v;
		}

		return null;
	}

	/** True if the list came from locally installed versions because Mojang was unreachable. */
	public boolean isOffline() {
		return offline;
	}

	/** Downloads Mojang's manifest; falls back to versions already installed in {@code mcDir}. */
	public static MinecraftVersions load(Path mcDir) throws IOException {
		try {
			return fromManifest(Json.read(HttpClient.readString(new URL(MANIFEST_URL))));
		} catch (IOException e) {
			MinecraftVersions local = mcDir != null ? fromInstalled(mcDir) : null;

			if (local == null || local.versions.isEmpty()) {
				throw new IOException("Could not download the version list from Mojang (" + e.getMessage()
						+ ") and no supported Minecraft version is installed yet. Check your internet connection.", e);
			}

			return local;
		}
	}

	public static MinecraftVersions fromManifest(Json manifest) {
		List<Json> all = manifest.at("versions").asJsonList();
		String firstTime = null;

		for (Json v : all) {
			if (v.at("id").asString().equals(FIRST_VERSION)) {
				firstTime = v.at("releaseTime").asString();
				break;
			}
		}

		if (firstTime == null) throw new IllegalStateException("Mojang's manifest does not list " + FIRST_VERSION);

		List<Version> ret = new ArrayList<>();

		for (Json v : all) { // the manifest is ordered newest first
			String type = v.at("type").asString();
			if (!type.equals("release") && !type.equals("snapshot")) continue; // old_alpha, old_beta, ...

			String time = v.at("releaseTime").asString();
			if (time.compareTo(firstTime) < 0) continue;

			String id = v.at("id").asString();
			ret.add(new Version(id, kindOf(id, type), time, v.has("url") ? v.at("url").asString() : null));
		}

		return new MinecraftVersions(ret, false);
	}

	/** Versions already installed by the launcher, used when Mojang can't be reached. */
	static MinecraftVersions fromInstalled(Path mcDir) throws IOException {
		Path versionsDir = mcDir.resolve("versions");
		if (!Files.isDirectory(versionsDir)) return null;

		String firstTime = null;
		List<Version> found = new ArrayList<>();

		try (DirectoryStream<Path> dirs = Files.newDirectoryStream(versionsDir)) {
			for (Path dir : dirs) {
				Path json = dir.resolve(dir.getFileName() + ".json");
				if (!Files.isRegularFile(json)) continue;

				Json meta;

				try (InputStream in = Files.newInputStream(json)) {
					meta = Json.read(Utils.readString(in));
				} catch (RuntimeException e) {
					continue; // not a version json we understand
				}

				if (meta.has("inheritsFrom") || !meta.has("releaseTime") || !meta.has("type")) continue; // modded profiles

				String id = meta.at("id").asString();
				Version v = new Version(id, kindOf(id, meta.at("type").asString()), meta.at("releaseTime").asString(), null);
				found.add(v);
				if (id.equals(FIRST_VERSION)) firstTime = v.releaseTime;
			}
		}

		List<Version> ret = new ArrayList<>();

		for (Version v : found) {
			if (firstTime != null ? v.releaseTime.compareTo(firstTime) >= 0 : isKnownInRange(v.id)) ret.add(v);
		}

		ret.sort((a, b) -> b.releaseTime.compareTo(a.releaseTime));
		return new MinecraftVersions(ret, true);
	}

	/** Without the manifest, accept 1.21.4+ release ids and the 26.x+ year-based scheme. */
	private static boolean isKnownInRange(String id) {
		String[] parts = id.split("[.-]");

		try {
			int major = Integer.parseInt(parts[0]);
			if (major >= 26) return true;
			if (major != 1 || parts.length < 3) return false;
			int minor = Integer.parseInt(parts[1]);
			int patch = Integer.parseInt(parts[2]);
			return minor > 21 || minor == 21 && patch >= 4;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	static Kind kindOf(String id, String type) {
		if (type.toLowerCase(Locale.ROOT).equals("release")) return Kind.RELEASE;
		if (PRE_RELEASE.matcher(id).matches()) return Kind.PRE_RELEASE;
		if (RELEASE_CANDIDATE.matcher(id).matches()) return Kind.RELEASE_CANDIDATE;
		return Kind.SNAPSHOT;
	}
}
