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
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import mjson.Json;

import net.fabricmc.installer.util.InstallerProgress;

/**
 * Creates Fiber instances for Prism Launcher and MultiMC (same "OneSix" instance format).
 *
 * <p>The instance contains Minecraft (downloaded by the launcher from Mojang) and one custom
 * component holding Fiber. All of Fiber's files are placed in the instance's {@code libraries/}
 * folder and marked {@code "MMC-hint": "local"}, so the launcher never downloads them.
 *
 * <p>The component uses the uid {@code net.fabricmc.fabric-loader}: launchers derive the mod
 * loader type from this uid, which makes them offer Fabric mods for download and update, the
 * same way Fiber reports itself to mods as {@code fabricloader}. Its displayed name is "Fiber Loader".
 */
public final class MultiMcInstance {
	public static final String COMPONENT_UID = "net.fabricmc.fabric-loader";
	public static final String COMPONENT_NAME = "Fiber Loader";
	public static final String ICON_KEY = "fiber";

	/** A Prism Launcher or MultiMC data folder. */
	public enum Flavor {
		PRISM("Prism Launcher", "prismlauncher.cfg"),
		MULTIMC("MultiMC", "multimc.cfg");

		public final String displayName;
		public final String configFile;

		Flavor(String displayName, String configFile) {
			this.displayName = displayName;
			this.configFile = configFile;
		}

		/** True if {@code dir} looks like this launcher's data folder. */
		public boolean matches(Path dir) {
			return dir != null && Files.isRegularFile(dir.resolve(configFile));
		}

		/** The usual data folder of an installed (non-portable) launcher, or null. */
		public Path defaultDir() {
			if (this != PRISM) return null; // MultiMC is portable: the user picks its folder

			String appData = System.getenv("APPDATA");
			if (appData == null) return null;

			Path dir = Paths.get(appData, "PrismLauncher");
			return matches(dir) ? dir : null;
		}
	}

	private MultiMcInstance() { }

	public static String instanceName(String gameVersion) {
		return ClientInstall.profileName(gameVersion);
	}

	/**
	 * Creates (or updates) the instance inside a launcher data folder.
	 * An existing instance keeps its worlds, mods and settings; only Fiber's files are replaced.
	 *
	 * @return the instance folder
	 */
	public static Path install(Flavor flavor, Path launcherDir, String gameVersion, EmbeddedFiles files, InstallerProgress progress) throws IOException {
		if (!flavor.matches(launcherDir)) {
			throw new FileNotFoundException(launcherDir + " is not a " + flavor.displayName + " folder (" + flavor.configFile
					+ " not found). Start " + flavor.displayName + " once, or choose its folder.");
		}

		Map<String, String> config = readConfig(launcherDir.resolve(flavor.configFile));
		Path instancesDir = resolve(launcherDir, config.get("InstanceDir"), "instances");
		Path iconsDir = resolve(launcherDir, config.get("IconsDir"), "icons");

		Path instanceDir = instancesDir.resolve(safeFolderName(instanceName(gameVersion)));
		writeInstance(instanceDir, gameVersion, files, progress);

		Files.createDirectories(iconsDir);
		copyIcon(iconsDir.resolve(ICON_KEY + ".png"));
		progress.updateProgress("Done");
		return instanceDir;
	}

	/**
	 * Writes the instance as a zip that Prism Launcher and MultiMC can import
	 * ("Add Instance" / "Import"), including the Fiber icon.
	 */
	public static void exportZip(Path zipFile, String gameVersion, EmbeddedFiles files, InstallerProgress progress) throws IOException {
		Path staging = Files.createTempDirectory("fiber-instance");

		try {
			String folder = safeFolderName(instanceName(gameVersion));
			Path instanceDir = staging.resolve(folder);
			writeInstance(instanceDir, gameVersion, files, progress);
			copyIcon(instanceDir.resolve(ICON_KEY + ".png")); // picked up by the launcher's importer

			progress.updateProgress("Writing " + zipFile.getFileName());
			Path parent = zipFile.toAbsolutePath().getParent();
			if (parent != null) Files.createDirectories(parent);
			zipDirectory(staging, zipFile);
		} finally {
			deleteRecursively(staging);
		}

		progress.updateProgress("Done");
	}

	static void writeInstance(Path instanceDir, String gameVersion, EmbeddedFiles files, InstallerProgress progress) throws IOException {
		Path librariesDir = instanceDir.resolve("libraries");
		Files.createDirectories(librariesDir);
		Files.createDirectories(instanceDir.resolve("patches"));

		Json libraries = Json.array();
		EmbeddedFiles.Library loader = null;

		for (EmbeddedFiles.Library lib : files.libraries()) {
			progress.updateProgress("Installing library " + lib.name);
			files.copyLibrary(lib, librariesDir.resolve(EmbeddedFiles.fileName(lib.path)));

			if (lib.name.startsWith(ClientInstall.LOADER_LIBRARY_PREFIX)) {
				loader = lib;
			} else {
				libraries.add(localLibrary(lib.name));
			}
		}

		if (loader == null) throw new IOException("The installer is damaged: the Fiber loader is missing.");

		if (files.hasIntermediary(gameVersion)) {
			progress.updateProgress("Installing mappings for Minecraft " + gameVersion);
			String name = EmbeddedFiles.intermediaryName(gameVersion);
			files.writeIntermediary(gameVersion, librariesDir.resolve(EmbeddedFiles.fileName(EmbeddedFiles.mavenPath(name))));
			libraries.add(localLibrary(name));
		}

		libraries.add(localLibrary(loader.name));

		Json requires = Json.array(Json.object().set("uid", "net.minecraft").set("equals", gameVersion));
		Json component = Json.object()
				.set("formatVersion", 1)
				.set("uid", COMPONENT_UID)
				.set("name", COMPONENT_NAME)
				.set("version", files.loaderVersion())
				.set("requires", requires)
				.set("mainClass", files.clientMainClass())
				.set("libraries", libraries);
		write(instanceDir.resolve("patches").resolve(COMPONENT_UID + ".json"), component.toString());

		Json pack = Json.object()
				.set("formatVersion", 1)
				.set("components", Json.array(
						Json.object()
								.set("uid", "net.minecraft")
								.set("version", gameVersion)
								.set("important", true)
								.set("cachedName", "Minecraft")
								.set("cachedVersion", gameVersion),
						Json.object()
								.set("uid", COMPONENT_UID)
								.set("version", files.loaderVersion())
								.set("cachedName", COMPONENT_NAME)
								.set("cachedVersion", files.loaderVersion())
								.set("cachedRequires", requires)));
		write(instanceDir.resolve("mmc-pack.json"), pack.toString());

		// Keep settings of an existing instance; only set what identifies it as Fiber.
		Path cfgFile = instanceDir.resolve("instance.cfg");
		Map<String, String> cfg = Files.isRegularFile(cfgFile) ? readConfig(cfgFile) : new LinkedHashMap<>();
		cfg.put("InstanceType", "OneSix");
		cfg.put("name", instanceName(gameVersion));
		cfg.put("iconKey", ICON_KEY);
		writeConfig(cfgFile, cfg);
	}

	private static Json localLibrary(String name) {
		return Json.object().set("name", name).set("MMC-hint", "local");
	}

	private static void copyIcon(Path dest) throws IOException {
		try (InputStream in = MultiMcInstance.class.getClassLoader().getResourceAsStream("fiber/icons/icon-128.png")) {
			if (in == null) throw new FileNotFoundException("The installer is damaged: missing the Fiber icon");
			Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
		}
	}

	private static Path resolve(Path base, String configured, String fallback) {
		if (configured == null || configured.trim().isEmpty()) return base.resolve(fallback);
		Path p = Paths.get(configured.trim());
		return p.isAbsolute() ? p : base.resolve(p);
	}

	/** Instance folder names must be valid on every OS. */
	static String safeFolderName(String name) {
		return name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
	}

	/** Reads the simple key=value format used by MultiMC and Prism (an optional [General] section is ignored). */
	static Map<String, String> readConfig(Path file) throws IOException {
		Map<String, String> ret = new LinkedHashMap<>();

		for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\r?\n")) {
			if (line.isEmpty() || line.startsWith("[") || line.startsWith("#") || line.startsWith(";")) continue;
			int eq = line.indexOf('=');
			if (eq > 0) ret.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
		}

		return ret;
	}

	private static void writeConfig(Path file, Map<String, String> values) throws IOException {
		StringBuilder sb = new StringBuilder();

		for (Map.Entry<String, String> e : values.entrySet()) {
			sb.append(e.getKey()).append('=').append(e.getValue()).append('\n');
		}

		write(file, sb.toString());
	}

	private static void write(Path file, String text) throws IOException {
		Files.write(file, text.getBytes(StandardCharsets.UTF_8));
	}

	private static void zipDirectory(Path root, Path zipFile) throws IOException {
		Path tmp = zipFile.resolveSibling(zipFile.getFileName() + ".tmp");

		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
			Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
				@Override
				public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
					zip.putNextEntry(new ZipEntry(root.relativize(file).toString().replace('\\', '/')));
					Files.copy(file, zip);
					zip.closeEntry();
					return FileVisitResult.CONTINUE;
				}
			});
		}

		Files.move(tmp, zipFile, StandardCopyOption.REPLACE_EXISTING);
	}

	private static void deleteRecursively(Path root) throws IOException {
		if (!Files.exists(root)) return;

		Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
				Files.delete(file);
				return FileVisitResult.CONTINUE;
			}

			@Override
			public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
				Files.delete(dir);
				return FileVisitResult.CONTINUE;
			}
		});
	}
}
