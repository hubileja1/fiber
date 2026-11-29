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

package dev.fiber.loader.crash;

import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import org.spongepowered.asm.mixin.transformer.meta.MixinMerged;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.ModContainerImpl;
import net.fabricmc.loader.impl.launch.FabricLauncherBase;
import net.fabricmc.loader.impl.util.LoaderUtil;
import net.fabricmc.loader.impl.util.UrlUtil;

/** {@link CrashAnalyzer.ModIndex} backed by the running loader. */
final class LoaderModIndex implements CrashAnalyzer.ModIndex {
	private final Map<Path, String> modByCodeSource = new HashMap<>();
	private final Map<String, String> modByMixinConfig = new HashMap<>();

	LoaderModIndex() {
		FabricLoaderImpl loader = FabricLoaderImpl.INSTANCE;

		for (ModContainerImpl mod : loader.getModsInternal()) {
			String id = mod.getMetadata().getId();

			for (Path p : mod.getCodeSourcePaths()) {
				modByCodeSource.put(LoaderUtil.normalizePath(p), id);
			}

			for (EnvType env : EnvType.values()) {
				for (String config : mod.getMetadata().getMixinConfigs(env)) {
					modByMixinConfig.put(config, id);
				}
			}
		}
	}

	@Override
	public String modForClass(String className) {
		ClassLoader cl = classLoader();
		if (cl == null) return null;

		String resource = className.replace('.', '/') + ".class";
		URL url = cl.getResource(resource);
		if (url == null) return null;

		try {
			Path source = LoaderUtil.normalizePath(UrlUtil.getCodeSource(url, resource));
			return modByCodeSource.get(source);
		} catch (Exception e) {
			return null;
		}
	}

	@Override
	public String modForMixinConfig(String configFile) {
		return modByMixinConfig.get(configFile);
	}

	@Override
	public String mixinForMethod(String className, String method) {
		ClassLoader cl = classLoader();
		if (cl == null) return null;

		try {
			// initialize=false: never run static initializers of a class while the game is crashing
			Class<?> cls = Class.forName(className, false, cl);

			for (Method m : cls.getDeclaredMethods()) {
				if (!m.getName().equals(method)) continue;
				MixinMerged merged = m.getAnnotation(MixinMerged.class);
				if (merged != null) return merged.mixin();
			}
		} catch (Throwable t) {
			// class not loadable now: no Mixin information
		}

		return null;
	}

	@Override
	public CrashAnalyzer.ModInfo info(String modId) {
		return FabricLoaderImpl.INSTANCE.getModContainer(modId)
				.map(mod -> new CrashAnalyzer.ModInfo(modId, mod.getMetadata().getName(),
						mod.getMetadata().getVersion().getFriendlyString(),
						mod.getMetadata().getContact().get("issues").orElse(null)))
				.orElse(null);
	}

	private static ClassLoader classLoader() {
		try {
			return FabricLauncherBase.getLauncher().getTargetClassLoader();
		} catch (RuntimeException e) {
			return null;
		}
	}
}
