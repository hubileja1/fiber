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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import mjson.Json;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import net.fabricmc.installer.util.InstallerProgress;
import net.fabricmc.installer.util.Utils;

/** Prism Launcher / MultiMC instances and the importable .zip; fully offline. */
public class MultiMcInstanceTest {
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	private EmbeddedFiles files;

	@Before
	public void setUp() throws IOException {
		files = EmbeddedFiles.load();
	}

	@Test
	public void prismInstanceForObfuscatedVersion() throws Exception {
		Path prism = launcherDir(MultiMcInstance.Flavor.PRISM, "");
		Path instance = MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, prism, "1.21.4", files, InstallerProgress.CONSOLE);

		Assert.assertEquals(prism.resolve("instances").resolve("Fiber 1.21.4"), instance);
		checkInstance(instance, "1.21.4", true);
		Assert.assertTrue("Fiber icon must be registered with the launcher", Files.isRegularFile(prism.resolve("icons/fiber.png")));
	}

	@Test
	public void prismInstanceForUnobfuscatedVersionHasNoMappings() throws Exception {
		Path prism = launcherDir(MultiMcInstance.Flavor.PRISM, "");
		Path instance = MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, prism, "26.3", files, InstallerProgress.CONSOLE);
		checkInstance(instance, "26.3", false);
	}

	@Test
	public void customInstanceAndIconFoldersFromLauncherConfig() throws Exception {
		Path custom = temp.newFolder("elsewhere").toPath();
		Path prism = launcherDir(MultiMcInstance.Flavor.PRISM, "InstanceDir=" + custom.resolve("inst") + "\nIconsDir=myicons\n");
		Path instance = MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, prism, "26.3", files, InstallerProgress.CONSOLE);

		Assert.assertEquals(custom.resolve("inst").resolve("Fiber 26.3"), instance);
		Assert.assertTrue(Files.isRegularFile(prism.resolve("myicons/fiber.png")));
	}

	@Test
	public void reinstallKeepsUserSettingsAndFiles() throws Exception {
		Path prism = launcherDir(MultiMcInstance.Flavor.PRISM, "");
		Path instance = MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, prism, "1.21.4", files, InstallerProgress.CONSOLE);

		Files.write(instance.resolve("instance.cfg"), "InstanceType=OneSix\nname=Fiber 1.21.4\nMaxMemAlloc=8192\niconKey=grass\n".getBytes(StandardCharsets.UTF_8));
		Path world = instance.resolve("minecraft/saves/My World/level.dat");
		Files.createDirectories(world.getParent());
		Files.write(world, new byte[] {1, 2, 3});

		MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, prism, "1.21.4", files, InstallerProgress.CONSOLE);

		Map<String, String> cfg = MultiMcInstance.readConfig(instance.resolve("instance.cfg"));
		Assert.assertEquals("8192", cfg.get("MaxMemAlloc"));
		Assert.assertEquals("fiber", cfg.get("iconKey"));
		Assert.assertTrue(Files.isRegularFile(world));
	}

	@Test
	public void multiMcInstance() throws Exception {
		Path mmc = launcherDir(MultiMcInstance.Flavor.MULTIMC, "");
		Path instance = MultiMcInstance.install(MultiMcInstance.Flavor.MULTIMC, mmc, "1.21.11", files, InstallerProgress.CONSOLE);
		checkInstance(instance, "1.21.11", true);
	}

	@Test(expected = FileNotFoundException.class)
	public void rejectsFolderThatIsNotALauncher() throws Exception {
		MultiMcInstance.install(MultiMcInstance.Flavor.PRISM, temp.newFolder("random").toPath(), "26.3", files, InstallerProgress.CONSOLE);
	}

	@Test
	public void zipExportIsImportable() throws Exception {
		Path out = temp.newFolder("out").toPath();
		Path zip = out.resolve(InstallTarget.zipFileName("1.21.4"));
		MultiMcInstance.exportZip(zip, "1.21.4", files, InstallerProgress.CONSOLE);

		Set<String> names = new HashSet<>();

		try (ZipFile zf = new ZipFile(zip.toFile())) {
			for (ZipEntry e : java.util.Collections.list(zf.entries())) names.add(e.getName());
		}

		Assert.assertTrue(names.contains("Fiber 1.21.4/instance.cfg"));
		Assert.assertTrue(names.contains("Fiber 1.21.4/mmc-pack.json"));
		Assert.assertTrue(names.contains("Fiber 1.21.4/patches/net.fabricmc.fabric-loader.json"));
		Assert.assertTrue(names.contains("Fiber 1.21.4/fiber.png"));
		Assert.assertTrue(names.contains("Fiber 1.21.4/libraries/intermediary-1.21.4.jar"));
		Assert.assertFalse("no temp files may leak into the archive", names.stream().anyMatch(n -> n.endsWith(".tmp")));
	}

	private Path launcherDir(MultiMcInstance.Flavor flavor, String config) throws IOException {
		Path dir = temp.newFolder(flavor.name().toLowerCase()).toPath();
		Files.write(dir.resolve(flavor.configFile), ("[General]\n" + config).getBytes(StandardCharsets.UTF_8));
		return dir;
	}

	/** Checks everything the launcher reads, and that every local library is present. */
	private void checkInstance(Path instance, String gameVersion, boolean expectMappings) throws IOException {
		Map<String, String> cfg = MultiMcInstance.readConfig(instance.resolve("instance.cfg"));
		Assert.assertEquals("OneSix", cfg.get("InstanceType"));
		Assert.assertEquals("Fiber " + gameVersion, cfg.get("name"));
		Assert.assertEquals("fiber", cfg.get("iconKey"));

		Json pack = Json.read(Utils.readString(instance.resolve("mmc-pack.json")));
		List<Json> components = pack.at("components").asJsonList();
		Assert.assertEquals("net.minecraft", components.get(0).at("uid").asString());
		Assert.assertEquals(gameVersion, components.get(0).at("version").asString());
		Assert.assertEquals("net.fabricmc.fabric-loader", components.get(1).at("uid").asString());
		Assert.assertEquals(files.loaderVersion(), components.get(1).at("version").asString());

		Json patch = Json.read(Utils.readString(instance.resolve("patches/net.fabricmc.fabric-loader.json")));
		Assert.assertEquals("Fiber Loader", patch.at("name").asString());
		Assert.assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", patch.at("mainClass").asString());
		Assert.assertEquals(gameVersion, patch.at("requires").at(0).at("equals").asString());

		boolean sawMappings = false;
		List<Json> libs = patch.at("libraries").asJsonList();

		for (Json lib : libs) {
			Assert.assertEquals("local", lib.at("MMC-hint").asString());
			String name = lib.at("name").asString();
			Path file = instance.resolve("libraries").resolve(EmbeddedFiles.fileName(EmbeddedFiles.mavenPath(name)));
			Assert.assertTrue("missing local library " + file, Files.isRegularFile(file));
			sawMappings |= name.startsWith("net.fabricmc:intermediary:");
		}

		Assert.assertEquals(expectMappings, sawMappings);
		Assert.assertTrue("loader must come last", libs.get(libs.size() - 1).at("name").asString().startsWith("dev.fiber:fiber-loader:"));
	}
}
