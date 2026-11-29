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

package dev.fiber.loader;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Properties;
import java.util.ResourceBundle;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedConstruction;
import org.mockito.Mockito;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.discovery.ModDiscoverer;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.launch.FabricLauncher;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.LoaderModMetadata;
import net.fabricmc.loader.impl.metadata.ModMetadataParser;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

public class FiberIdentityTest {
	private FabricLoaderImpl loader;
	private MockedConstruction<FabricLoaderImpl> loaderConstruction;

	@BeforeEach
	public void setUp() {
		GameProvider provider = mock();
		when(provider.getBuiltinMods()).thenReturn(Collections.emptyList());

		FabricLauncher launcher = mock();
		when(launcher.getEnvironmentType()).thenReturn(EnvType.SERVER);
		when(launcher.isDevelopment()).thenReturn(false);
		resetLauncher();
		FabricLauncherBase.setLauncher(launcher);

		loader = mock();
		when(loader.getGameProvider()).thenReturn(provider);
		when(loader.isDevelopmentEnvironment()).thenReturn(false);
		loaderConstruction = Mockito.mockConstructionWithAnswer(FabricLoaderImpl.class, invocation -> loader);
	}

	@AfterEach
	public void tearDown() {
		loaderConstruction.close();
		resetLauncher();
	}

	/** FabricLauncherBase only allows one setLauncher call per JVM; tests share the JVM. */
	private static void resetLauncher() {
		try {
			java.lang.reflect.Field field = FabricLauncherBase.class.getDeclaredField("launcher");
			field.setAccessible(true);
			field.set(null, null);
		} catch (ReflectiveOperationException e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void discoveryExposesFiberMod() throws Exception {
		ModDiscoverer discoverer = new ModDiscoverer(mock(VersionOverrides.class), mock(DependencyOverrides.class));
		List<ModCandidateImpl> mods = discoverer.discoverMods(loader, new HashMap<String, Set<ModCandidateImpl>>());

		ModCandidateImpl fiber = mods.stream().filter(m -> m.getId().equals(Fiber.MOD_ID)).findFirst()
				.orElseThrow(() -> new AssertionError("builtin 'fiber' mod not discovered"));
		Assertions.assertEquals(Fiber.VERSION, fiber.getVersion().getFriendlyString());
		Assertions.assertEquals("Fiber", fiber.getMetadata().getName());
		Assertions.assertEquals("builtin", fiber.getMetadata().getType());
		Assertions.assertEquals(Fiber.ISSUES, fiber.getMetadata().getContact().get("issues").orElse(null));
	}

	@Test
	public void fabricloaderModKeepsUpstreamVersion() throws Exception {
		// The test classpath also contains test mods; pick the loader's own descriptor.
		java.net.URL url = null;

		for (java.net.URL candidate : Collections.list(FiberIdentityTest.class.getClassLoader().getResources("fabric.mod.json"))) {
			try (InputStream probe = candidate.openStream()) {
				String text = new String(readAll(probe), java.nio.charset.StandardCharsets.UTF_8);
				if (text.matches("(?s).*\"id\"\\s*:\\s*\"fabricloader\".*")) url = candidate;
			}
		}

		Assertions.assertNotNull(url, "loader fabric.mod.json missing from resources");

		try (InputStream in = url.openStream()) {
			LoaderModMetadata meta = ModMetadataParser.parseMetadata(in, "fabric.mod.json", Collections.emptyList(),
					new VersionOverrides(), new DependencyOverrides(Paths.get("missing")), false);
			Assertions.assertEquals(FabricLoaderImpl.MOD_ID, meta.getId());
			Assertions.assertEquals(FabricLoaderImpl.VERSION, meta.getVersion().getFriendlyString(),
					"'fabricloader' must report the upstream version so mod dependencies resolve");
			assertNoFabricBranding(meta);
		}
	}

	@Test
	public void builtinFiberModHasNoFabricBranding() {
		assertNoFabricBranding(Fiber.createBuiltinMod().metadata);
	}

	@Test
	public void describeMentionsBothVersions() {
		String s = Fiber.describe();
		Assertions.assertTrue(s.startsWith("Fiber " + Fiber.VERSION), s);
		Assertions.assertEquals(FabricLoaderImpl.VERSION, Fiber.VERSION, "Fiber is versioned like upstream Fabric Loader");
	}

	@Test
	public void fiberPropertiesAliasFabricProperties() {
		Properties props = new Properties();
		props.setProperty("fiber.debug.disableModIds", "a,b");
		props.setProperty("fiber.gameVersion", "26.3");
		props.setProperty("fabric.gameVersion", "1.21.4"); // explicit fabric.* wins

		FiberProperties.applyAliases(props);

		Assertions.assertEquals("a,b", props.getProperty("fabric.debug.disableModIds"));
		Assertions.assertEquals("1.21.4", props.getProperty("fabric.gameVersion"));
	}

	@Test
	public void messagesAreEnglishOnly() {
		Assertions.assertNull(FiberIdentityTest.class.getClassLoader().getResource("net/fabricmc/loader/Messages_zh_CN.properties"),
				"non-English translations must not be packaged");
		ResourceBundle bundle = ResourceBundle.getBundle("net/fabricmc/loader/Messages", java.util.Locale.CHINA);
		Assertions.assertEquals("client", bundle.getString("environment.client"));
	}

	private static byte[] readAll(InputStream in) throws java.io.IOException {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		byte[] buf = new byte[4096];
		int n;

		while ((n = in.read(buf)) > 0) out.write(buf, 0, n);

		return out.toByteArray();
	}

	private static void assertNoFabricBranding(ModMetadata meta) {
		Assertions.assertFalse(meta.getName().contains("Fabric"), "name: " + meta.getName());
		Assertions.assertFalse(meta.getDescription().contains("Fabric"), "description: " + meta.getDescription());
		meta.getAuthors().forEach(a -> Assertions.assertFalse(a.getName().contains("Fabric"), "author: " + a.getName()));
	}
}
