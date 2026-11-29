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

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;

import net.fabricmc.installer.util.Utils;

/** Where Fiber gets installed. */
public enum InstallTarget {
	/** The official Minecraft Launcher: version folder + launcher profile. */
	OFFICIAL("Minecraft Launcher", "official"),
	/** Prism Launcher: a new instance. */
	PRISM("Prism Launcher", "prism"),
	/** MultiMC (portable): a new instance in the chosen MultiMC folder. */
	MULTIMC("MultiMC", "multimc"),
	/** Launchers that read the .minecraft/versions folder (SKLauncher, Legacy Launcher, ...). */
	FOLDER("Other (.minecraft folder)", "folder"),
	/** An instance archive to import into Prism Launcher, MultiMC and compatible launchers. */
	ZIP("Instance .zip (import)", "zip");

	public final String displayName;
	/** Name used on the command line ({@code -target}). */
	public final String cliName;

	InstallTarget(String displayName, String cliName) {
		this.displayName = displayName;
		this.cliName = cliName;
	}

	/** Only the launchers reading launcher_profiles.json get a profile. */
	public boolean supportsProfile() {
		return this == OFFICIAL || this == FOLDER;
	}

	/** Label of the location row. */
	public String locationLabel() {
		switch (this) {
		case PRISM: return "Prism Launcher Folder";
		case MULTIMC: return "MultiMC Folder";
		case ZIP: return "Save .zip To";
		default: return "Select Install Location";
		}
	}

	/** A sensible default location, or "" if the user has to choose (portable MultiMC). */
	public String defaultLocation() {
		switch (this) {
		case PRISM: {
			Path dir = MultiMcInstance.Flavor.PRISM.defaultDir();
			if (dir != null) return dir.toString();
			String appData = System.getenv("APPDATA");
			return appData != null ? Paths.get(appData, "PrismLauncher").toString() : "";
		}
		case MULTIMC:
			return "";
		case ZIP: {
			Path desktop = Paths.get(System.getProperty("user.home", "."), "Desktop");
			return (Files.isDirectory(desktop) ? desktop : Paths.get(System.getProperty("user.home", "."))).toString();
		}
		default:
			return Utils.findDefaultInstallDir().toString();
		}
	}

	/** The target to preselect: the official launcher if present, else Prism if present. */
	public static InstallTarget detectDefault() {
		if (Files.isDirectory(Utils.findDefaultInstallDir()) && !Main.LauncherType.installed(Utils.findDefaultInstallDir()).isEmpty()) {
			return OFFICIAL;
		}

		return MultiMcInstance.Flavor.PRISM.defaultDir() != null ? PRISM : OFFICIAL;
	}

	public static InstallTarget fromCli(String name) {
		for (InstallTarget t : values()) {
			if (t.cliName.equals(name.toLowerCase(Locale.ROOT))) return t;
		}

		throw new IllegalArgumentException("Unknown target '" + name + "'. Use official, prism, multimc, folder or zip.");
	}

	/** File name of the exported instance archive. */
	public static String zipFileName(String gameVersion) {
		return MultiMcInstance.safeFolderName(MultiMcInstance.instanceName(gameVersion)) + ".zip";
	}

	@Override
	public String toString() {
		return displayName;
	}
}
