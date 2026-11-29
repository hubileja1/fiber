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

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Date;

import mjson.Json;

import net.fabricmc.installer.util.InstallerProgress;
import net.fabricmc.installer.util.Utils;

/**
 * Installs Fiber into a Minecraft launcher directory.
 *
 * <p>Writes {@code versions/<id>/<id>.json} (a version that inherits from vanilla, so the
 * launcher downloads Minecraft itself from Mojang), copies the embedded libraries into
 * {@code libraries/} and optionally adds a "Fiber &lt;version&gt;" launcher profile with
 * the Fiber icon.
 */
public final class ClientInstall {
	public static final String VERSION_PREFIX = "fiber-loader";
	public static final String PROFILE_NAME_PREFIX = "Fiber ";
	static final String LOADER_LIBRARY_PREFIX = "dev.fiber:fiber-loader:";

	/** Same JVM arguments the upstream installer uses for its client profiles. */
	private static final String[] JVM_ARGS = {
			"-XX:+UnlockDiagnosticVMOptions",
			"-XX:-UseBASE64Intrinsics",
			"-DFabricMcEmu= net.minecraft.client.main.Main "
	};

	private ClientInstall() { }

	public static String versionId(String loaderVersion, String gameVersion) {
		return VERSION_PREFIX + "-" + loaderVersion + "-" + gameVersion;
	}

	public static String profileKey(String gameVersion) {
		return VERSION_PREFIX + "-" + gameVersion;
	}

	public static String profileName(String gameVersion) {
		return PROFILE_NAME_PREFIX + gameVersion;
	}

	/**
	 * Installs the Fiber version for {@code gameVersion}.
	 *
	 * @return the launcher version id
	 */
	public static String install(Path mcDir, String gameVersion, EmbeddedFiles files, InstallerProgress progress) throws IOException {
		if (!Files.isDirectory(mcDir)) {
			throw new FileNotFoundException("No Minecraft launcher directory found at " + mcDir + ". Run the Minecraft Launcher once, or choose its folder.");
		}

		String id = versionId(files.loaderVersion(), gameVersion);
		Path librariesDir = mcDir.resolve("libraries");
		Json libraries = Json.array();

		EmbeddedFiles.Library loaderLib = null;

		for (EmbeddedFiles.Library lib : files.libraries()) {
			progress.updateProgress("Installing library " + lib.name);
			files.installLibrary(lib, librariesDir);

			if (lib.name.startsWith(LOADER_LIBRARY_PREFIX)) {
				loaderLib = lib; // added last, after the mappings, as in the upstream profile layout
			} else {
				libraries.add(library(lib.name, lib.path, lib.sha1, lib.size));
			}
		}

		if (loaderLib == null) throw new IOException("The installer is damaged: the Fiber loader is missing.");

		if (files.hasIntermediary(gameVersion)) {
			progress.updateProgress("Installing mappings for Minecraft " + gameVersion);
			String name = EmbeddedFiles.intermediaryName(gameVersion);
			Path jar = files.installIntermediary(gameVersion, librariesDir);
			libraries.add(library(name, EmbeddedFiles.mavenPath(name), Utils.sha1String(jar), Files.size(jar)));
		}

		libraries.add(library(loaderLib.name, loaderLib.path, loaderLib.sha1, loaderLib.size));

		String now = Utils.ISO_8601.format(new Date());
		Json version = Json.object()
				.set("id", id)
				.set("inheritsFrom", gameVersion)
				.set("releaseTime", now)
				.set("time", now)
				.set("type", "release")
				.set("mainClass", files.clientMainClass())
				.set("arguments", Json.object().set("game", Json.array()).set("jvm", Json.array((Object[]) JVM_ARGS)))
				.set("libraries", libraries);

		Path versionDir = mcDir.resolve("versions").resolve(id);
		Files.createDirectories(versionDir);
		Files.deleteIfExists(versionDir.resolve(id + ".jar")); // the launcher builds it from the parent version
		Files.write(versionDir.resolve(id + ".json"), version.toString().getBytes(StandardCharsets.UTF_8));

		Files.createDirectories(mcDir.resolve("mods"));
		progress.updateProgress("Done");
		return id;
	}

	/**
	 * Adds or updates the "Fiber &lt;game version&gt;" profile in a launcher profile file.
	 * The Fiber icon is always (re)applied so the profile is recognisable in the launcher.
	 */
	public static void createProfile(Path launcherProfiles, String versionId, String gameVersion) throws IOException {
		if (!Files.isRegularFile(launcherProfiles)) {
			throw new FileNotFoundException("Could not find " + launcherProfiles.getFileName() + ". Run the Minecraft Launcher once before installing.");
		}

		Json root = Json.read(Utils.readString(launcherProfiles));
		Json profiles = root.at("profiles");

		if (profiles == null || !profiles.isObject()) {
			profiles = Json.object();
			root.set("profiles", profiles);
		}

		String key = profileKey(gameVersion);
		Json profile = profiles.at(key);
		String now = Utils.ISO_8601.format(new Date());

		if (profile == null) {
			profile = Json.object().set("type", "custom").set("created", now);
			profiles.set(key, profile);
		}

		profile.set("name", profileName(gameVersion));
		profile.set("lastVersionId", versionId);
		profile.set("lastUsed", now); // newest profile is preselected in the launcher
		profile.set("icon", profileIcon());

		Utils.writeToFile(launcherProfiles, root.toString());
	}

	/** The Fiber icon as a data URI, the format the Minecraft Launcher accepts for custom icons. */
	public static String profileIcon() throws IOException {
		try (InputStream in = EmbeddedFiles.class.getClassLoader().getResourceAsStream("profile_icon.png")) {
			if (in == null) throw new FileNotFoundException("The installer is damaged: missing profile_icon.png");
			return "data:image/png;base64," + Base64.getEncoder().encodeToString(EmbeddedFiles.readAll(in));
		}
	}

	private static Json library(String name, String path, String sha1, long size) {
		// An empty URL tells the launcher not to download the file: the installer has placed it already.
		Json artifact = Json.object().set("path", path).set("sha1", sha1).set("size", size).set("url", "");
		return Json.object().set("name", name).set("downloads", Json.object().set("artifact", artifact));
	}
}
