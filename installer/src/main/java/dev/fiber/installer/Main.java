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

import java.awt.GraphicsEnvironment;
import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.fabricmc.installer.util.ArgumentParser;
import net.fabricmc.installer.util.CrashDialog;
import net.fabricmc.installer.util.InstallerProgress;
import net.fabricmc.installer.util.OperatingSystem;
import net.fabricmc.installer.util.Utils;

public final class Main {
	public static final String TITLE = "Fiber Installer";

	private Main() { }

	public static void main(String[] args) throws Exception {
		if (OperatingSystem.CURRENT == OperatingSystem.WINDOWS) {
			// Use the operating system certificate store for Mojang's HTTPS endpoints
			System.setProperty("javax.net.ssl.trustStoreType", "WINDOWS-ROOT");
		}

		System.setProperty("java.net.useSystemProxies", "true");
		System.out.println("Loading " + TITLE + " " + version());

		ArgumentParser arguments = ArgumentParser.create(args);
		String command = arguments.getCommand().orElse(null);

		if (command == null && GraphicsEnvironment.isHeadless()) command = "help";

		if (command == null) {
			try {
				InstallerWindow.start();
			} catch (Exception e) {
				e.printStackTrace();
				new CrashDialog(e);
			}
		} else if (command.equals("client")) {
			installCli(arguments);
		} else {
			System.out.println("Usage:");
			System.out.println("  (no arguments)  open the installer window");
			System.out.println("  client -dir <launcher dir> -mcversion <version, default: latest release> [-snapshot]");
			System.out.println("         [-noprofile] [-launcher win32|microsoft_store]");
		}
	}

	static String version() {
		String v = Main.class.getPackage().getImplementationVersion();
		return v != null ? v : "(development)";
	}

	private static void installCli(ArgumentParser args) throws Exception {
		Path dir = Paths.get(args.getOrDefault("dir", () -> Utils.findDefaultInstallDir().toString())).toAbsolutePath();
		EmbeddedFiles files = EmbeddedFiles.load();
		String gameVersion = args.get("mcversion");

		if (gameVersion == null) {
			List<MinecraftVersions.Version> list = MinecraftVersions.load(dir).list(args.has("snapshot"));
			if (list.isEmpty()) throw new IllegalStateException("No supported Minecraft version found");
			gameVersion = list.get(0).id;
		} else if (!files.hasIntermediary(gameVersion)) {
			// Validate against Mojang's list unless it's a version whose mappings are embedded.
			MinecraftVersions versions = MinecraftVersions.load(dir);

			if (versions.find(gameVersion) == null) {
				throw new IllegalArgumentException("Minecraft " + gameVersion + " is not supported. Fiber supports "
						+ MinecraftVersions.FIRST_VERSION + " and newer.");
			}
		}

		String versionId = ClientInstall.install(dir, gameVersion, files, InstallerProgress.CONSOLE);
		System.out.println("Installed " + versionId);

		if (args.has("noprofile")) return;

		List<LauncherType> types = LauncherType.installed(dir);
		LauncherType type;

		if (args.has("launcher")) {
			type = LauncherType.valueOf(args.get("launcher").toUpperCase(Locale.ROOT));
		} else if (types.size() == 1) {
			type = types.get(0);
		} else if (types.isEmpty()) {
			throw new FileNotFoundException("No launcher_profiles.json found in " + dir + ". Run the Minecraft Launcher once, or pass -noprofile.");
		} else {
			throw new IllegalArgumentException("Both the standalone and the Microsoft Store launcher are installed; choose one with -launcher win32|microsoft_store");
		}

		ClientInstall.createProfile(dir.resolve(type.profileFile), versionId, gameVersion);
		System.out.println("Created launcher profile \"" + ClientInstall.profileName(gameVersion) + "\"");
	}

	/** The two Minecraft Launcher variants on Windows keep separate profile files. */
	public enum LauncherType {
		WIN32("launcher_profiles.json", "Standalone (Win32)"),
		MICROSOFT_STORE("launcher_profiles_microsoft_store.json", "Microsoft Store / Xbox");

		public final String profileFile;
		public final String displayName;

		LauncherType(String profileFile, String displayName) {
			this.profileFile = profileFile;
			this.displayName = displayName;
		}

		public static List<LauncherType> installed(Path mcDir) {
			List<LauncherType> ret = new ArrayList<>();

			for (LauncherType t : values()) {
				if (Files.isRegularFile(mcDir.resolve(t.profileFile))) ret.add(t);
			}

			return ret;
		}
	}
}
