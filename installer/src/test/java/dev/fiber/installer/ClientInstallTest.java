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

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipFile;

import javax.imageio.ImageIO;

import mjson.Json;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import net.fabricmc.installer.util.InstallerProgress;
import net.fabricmc.installer.util.Utils;

/**
 * Installs into a temporary launcher directory and checks everything the
 * Minecraft Launcher will read. Runs fully offline.
 */
public class ClientInstallTest {
	@Rule
	public TemporaryFolder temp = new TemporaryFolder();

	private Path mcDir;
	private EmbeddedFiles files;

	@Before
	public void setUp() throws IOException {
		mcDir = temp.newFolder(".minecraft").toPath();
		// What a freshly started launcher leaves behind, plus a user's own profile that must survive.
		Json profiles = Json.object().set("profiles", Json.object()
				.set("latest-release", Json.object().set("name", "").set("type", "latest-release").set("lastVersionId", "latest-release")));
		Files.write(mcDir.resolve("launcher_profiles.json"), profiles.toString().getBytes(StandardCharsets.UTF_8));
		files = EmbeddedFiles.load();
	}

	@Test
	public void installObfuscatedVersionWithIntermediary() throws Exception {
		Json version = install("1.21.4");

		List<Json> libs = version.at("libraries").asJsonList();
		Assert.assertEquals("net.fabricmc:intermediary:1.21.4", libs.get(libs.size() - 2).at("name").asString());
		Assert.assertTrue("loader must come last", libs.get(libs.size() - 1).at("name").asString().startsWith("dev.fiber:fiber-loader:"));

		Path mappingsJar = mcDir.resolve("libraries/net/fabricmc/intermediary/1.21.4/intermediary-1.21.4.jar");

		try (ZipFile zip = new ZipFile(mappingsJar.toFile())) {
			String header = new String(EmbeddedFiles.readAll(zip.getInputStream(zip.getEntry("mappings/mappings.tiny"))), StandardCharsets.UTF_8).split("\n")[0];
			Assert.assertEquals("v1\tofficial\tintermediary", header.trim());
		}
	}

	@Test
	public void installUnobfuscatedVersionWithoutMappings() throws Exception {
		Json version = install("26.3");

		for (Json lib : version.at("libraries").asJsonList()) {
			Assert.assertFalse("26.x must not use intermediary", lib.at("name").asString().contains("intermediary"));
		}
	}

	@Test
	public void newestObfuscatedVersionMappingsAreEmbedded() throws Exception {
		Assert.assertTrue(files.hasIntermediary("1.21.11"));
		Assert.assertFalse(files.hasIntermediary("26.1"));
		Assert.assertTrue(new String(files.extractMappings("1.21.11"), StandardCharsets.UTF_8).startsWith("v1\tofficial\tintermediary"));
	}

	@Test
	public void profileHasFiberNameAndIcon() throws Exception {
		install("1.21.4");
		ClientInstall.createProfile(mcDir.resolve("launcher_profiles.json"), ClientInstall.versionId(files.loaderVersion(), "1.21.4"), "1.21.4");

		Json profiles = Json.read(Utils.readString(mcDir.resolve("launcher_profiles.json"))).at("profiles");
		Assert.assertTrue("existing profiles must be kept", profiles.has("latest-release"));

		Json profile = profiles.at("fiber-loader-1.21.4");
		Assert.assertEquals("Fiber 1.21.4", profile.at("name").asString());
		Assert.assertEquals("custom", profile.at("type").asString());
		Assert.assertEquals(ClientInstall.versionId(files.loaderVersion(), "1.21.4"), profile.at("lastVersionId").asString());

		String icon = profile.at("icon").asString();
		Assert.assertTrue(icon.startsWith("data:image/png;base64,"));
		BufferedImage image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(icon.substring(icon.indexOf(',') + 1))));
		Assert.assertEquals(128, image.getWidth());
		Assert.assertEquals(128, image.getHeight());
		Assert.assertTrue("the icon must have transparent rounded corners", (image.getRGB(0, 0) >>> 24) == 0);
	}

	@Test
	public void reinstallUpdatesProfileAndRestoresIcon() throws Exception {
		install("26.3");
		Path profilesFile = mcDir.resolve("launcher_profiles.json");
		ClientInstall.createProfile(profilesFile, "old-id", "26.3");

		Json root = Json.read(Utils.readString(profilesFile));
		root.at("profiles").at("fiber-loader-26.3").set("icon", "Grass");
		Utils.writeToFile(profilesFile, root.toString());

		ClientInstall.createProfile(profilesFile, ClientInstall.versionId(files.loaderVersion(), "26.3"), "26.3");
		Json profile = Json.read(Utils.readString(profilesFile)).at("profiles").at("fiber-loader-26.3");
		Assert.assertTrue(profile.at("icon").asString().startsWith("data:image/png;base64,"));
		Assert.assertEquals(ClientInstall.versionId(files.loaderVersion(), "26.3"), profile.at("lastVersionId").asString());
	}

	private Json install(String gameVersion) throws Exception {
		String id = ClientInstall.install(mcDir, gameVersion, files, InstallerProgress.CONSOLE);
		Assert.assertEquals("fiber-loader-" + files.loaderVersion() + "-" + gameVersion, id);

		Path json = mcDir.resolve("versions").resolve(id).resolve(id + ".json");
		Json version = Json.read(Utils.readString(json));
		Assert.assertEquals(id, version.at("id").asString());
		Assert.assertEquals(gameVersion, version.at("inheritsFrom").asString());
		Assert.assertEquals("net.fabricmc.loader.impl.launch.knot.KnotClient", version.at("mainClass").asString());
		Assert.assertTrue(Files.isDirectory(mcDir.resolve("mods")));

		// Every library must be on disk with the checksum the launcher will verify, and must not be downloaded.
		for (Json lib : version.at("libraries").asJsonList()) {
			Json artifact = lib.at("downloads").at("artifact");
			Path file = mcDir.resolve("libraries").resolve(artifact.at("path").asString());
			Assert.assertTrue("missing " + file, Files.isRegularFile(file));
			Assert.assertEquals(artifact.at("sha1").asString(), Utils.sha1String(file));
			Assert.assertEquals(artifact.at("size").asLong(), Files.size(file));
			Assert.assertEquals("", artifact.at("url").asString());
		}

		return version;
	}
}
