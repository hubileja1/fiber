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

package dev.fiber.loader.diagnostics;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.FabricUtil;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.ext.IExtension;
import org.spongepowered.asm.mixin.transformer.ext.IExtensionRegistry;
import org.spongepowered.asm.mixin.transformer.ext.ITargetClassContext;

import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Times how long Mixin takes to apply each mod's mixins.
 *
 * <p>Many mods (performance mods in particular) have no entrypoints and only change the game
 * through Mixins, which are applied whenever a targeted class loads. This extension measures
 * each application and splits it between the mods whose mixins were applied, by mixin count.
 */
public final class MixinTimingExtension implements IExtension {
	public static final String STAGE = "mixins";

	private static Field mixinsField;

	private final ThreadLocal<Long> start = new ThreadLocal<>();

	/** Registers the extension with the active Mixin transformer; failures only disable the timing. */
	public static void register(IMixinTransformer transformer) {
		try {
			IExtensionRegistry registry = transformer.getExtensions();

			if (registry instanceof Extensions) {
				((Extensions) registry).add(new MixinTimingExtension());
			}
		} catch (Throwable t) {
			Log.debug(LogCategory.MIXIN, "Mixin timing unavailable: %s", t);
		}
	}

	@Override
	public boolean checkActive(MixinEnvironment environment) {
		return true;
	}

	@Override
	public void preApply(ITargetClassContext context) {
		start.set(System.nanoTime());
	}

	@Override
	public void postApply(ITargetClassContext context) {
		Long begin = start.get();
		if (begin == null) return;

		start.remove();
		long nanos = System.nanoTime() - begin;
		Map<String, Integer> perMod = mixinsPerMod(context);
		if (perMod.isEmpty()) return;

		int total = 0;

		for (int n : perMod.values()) total += n;

		for (Map.Entry<String, Integer> e : perMod.entrySet()) {
			StartupProfiler.recordEntrypoint(STAGE, e.getKey(), nanos * e.getValue() / total);
		}
	}

	@Override
	public void export(MixinEnvironment env, String name, boolean force, ClassNode classNode) {
	}

	private static Map<String, Integer> mixinsPerMod(ITargetClassContext context) {
		Map<String, Integer> ret = new HashMap<>();

		try {
			if (mixinsField == null) {
				Field f = context.getClass().getDeclaredField("mixins");
				f.setAccessible(true);
				mixinsField = f;
			}

			for (Object o : (Collection<?>) mixinsField.get(context)) {
				if (!(o instanceof IMixinInfo)) continue;
				String modId = ((IMixinInfo) o).getConfig().getDecoration(FabricUtil.KEY_MOD_ID);
				if (modId == null) modId = "(unknown)";
				Integer n = ret.get(modId);
				ret.put(modId, n != null ? n + 1 : 1);
			}
		} catch (Throwable t) {
			// Mixin internals changed: no per-mod attribution
		}

		return ret;
	}
}
