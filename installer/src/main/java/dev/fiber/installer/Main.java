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
			System.out.println("  client [-target official|prism|multimc|folder|zip] [-dir <folder>]");
			System.out.println("         [-mcversion <version, default: latest release>] [-snapshot]");
			System.out.println("         [-noprofile] [-launcher win32|microsoft_store]");
			System.out.println("  -dir is the .minecraft folder (official, folder), the launcher's data folder");
			System.out.println("  (prism, multimc) or the folder to save the instance .zip in (zip).");
		}
	}

	static String version() {
		String v = Main.class.getPackage().getImplementationVersion();
		return v != null ? v : "(development)";
	}

	private static void installCli(ArgumentParser args) throws Exception {
		InstallTarget target = args.has("target") ? InstallTarget.fromCli(args.get("target")) : InstallTarget.OFFICIAL;
		String dirArg = args.get("dir");

		if (dirArg == null) {
			dirArg = target.defaultLocation();
			if (dirArg.isEmpty()) throw new IllegalArgumentException("Pass the " + target.displayName + " folder with -dir");
		}

		Path dir = Paths.get(dirArg).toAbsolutePath();
		EmbeddedFiles files = EmbeddedFiles.load();
		String gameVersion = args.get("mcversion");
		Path versionSource = target.supportsProfile() ? dir : null;

		if (gameVersion == null) {
			List<MinecraftVersions.Version> list = MinecraftVersions.load(versionSource).list(args.has("snapshot"));
			if (list.isEmpty()) throw new IllegalStateException("No supported Minecraft version found");
			gameVersion = list.get(0).id;
		} else if (!files.hasIntermediary(gameVersion)) {
			// Validate against Mojang's list unless it's a version whose mappings are embedded.
			if (MinecraftVersions.load(versionSource).find(gameVersion) == null) {
				throw new IllegalArgumentException("Minecraft " + gameVersion + " is not supported. Fiber supports "
						+ MinecraftVersions.FIRST_VERSION + " and newer.");
			}
		}

		switch (target) {
		case PRISM:
		case MULTIMC: {
			MultiMcInstance.Flavor flavor = target == InstallTarget.PRISM ? MultiMcInstance.Flavor.PRISM : MultiMcInstance.Flavor.MULTIMC;
			Path instance = MultiMcInstance.install(flavor, dir, gameVersion, files, InstallerProgress.CONSOLE);
			System.out.println("Created " + flavor.displayName + " instance \"" + MultiMcInstance.instanceName(gameVersion) + "\" in " + instance);
			return;
		}
		case ZIP: {
			Path zip = dir.resolve(InstallTarget.zipFileName(gameVersion));
			MultiMcInstance.exportZip(zip, gameVersion, files, InstallerProgress.CONSOLE);
			System.out.println("Saved instance to " + zip);
			return;
		}
		default:
			break;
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
			if (target == InstallTarget.FOLDER) return; // launchers without profile files just list the version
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
