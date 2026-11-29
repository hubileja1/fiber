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

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Measures how long each mod takes to start.
 *
 * <p>A mod's time is the wall time spent in its entrypoints ({@code preLaunch}, {@code main},
 * {@code client}/{@code server}) plus the time Mixin spends applying its mixins to game classes
 * ({@code mixins}, see {@link MixinTimingExtension}). Loader phases (discovery, resolution, Mixin
 * setup) are recorded separately. When the last standard entrypoint stage finishes, a summary is
 * written to the log; Mixin times keep growing afterwards as more classes load.
 */
public final class StartupProfiler {
	/** Entrypoint stages, in the order the game runs them. */
	public static final List<String> STAGES = Collections.unmodifiableList(java.util.Arrays.asList("preLaunch", "main", "client", "server", "mixins"));

	private static final Map<String, Map<String, Long>> MOD_STAGE_NANOS = new LinkedHashMap<>();
	private static final Map<String, Long> PHASE_NANOS = new LinkedHashMap<>();
	private static volatile boolean summaryLogged;

	private StartupProfiler() { }

	/** Records time spent in one mod's entrypoint for {@code stage}. */
	public static synchronized void recordEntrypoint(String stage, String modId, long nanos) {
		Map<String, Long> stages = MOD_STAGE_NANOS.get(modId);

		if (stages == null) {
			stages = new LinkedHashMap<>();
			MOD_STAGE_NANOS.put(modId, stages);
		}

		Long previous = stages.get(stage);
		stages.put(stage, (previous != null ? previous : 0L) + nanos);
	}

	/** Records a loader phase such as mod discovery. */
	public static synchronized void recordPhase(String phase, long nanos) {
		Long previous = PHASE_NANOS.get(phase);
		PHASE_NANOS.put(phase, (previous != null ? previous : 0L) + nanos);
	}

	/** Called after an entrypoint stage ran for all mods. */
	public static void stageFinished(String stage) {
		if (("client".equals(stage) || "server".equals(stage)) && !summaryLogged) {
			summaryLogged = true;
			dev.fiber.loader.cache.TransformCache.startupFinished();
			Log.info(LogCategory.GENERAL, "%s", summary());
		}
	}

	/** Total entrypoint time per mod in nanoseconds, slowest first. */
	public static synchronized Map<String, Long> totalsByMod() {
		List<Map.Entry<String, Long>> entries = new ArrayList<>();

		for (Map.Entry<String, Map<String, Long>> e : MOD_STAGE_NANOS.entrySet()) {
			long sum = 0;

			for (long v : e.getValue().values()) sum += v;

			entries.add(new java.util.AbstractMap.SimpleImmutableEntry<>(e.getKey(), sum));
		}

		entries.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
		Map<String, Long> ret = new LinkedHashMap<>();

		for (Map.Entry<String, Long> e : entries) ret.put(e.getKey(), e.getValue());

		return ret;
	}

	/** Per-stage entrypoint time of one mod in nanoseconds (empty if it has no entrypoints). */
	public static synchronized Map<String, Long> stagesOf(String modId) {
		Map<String, Long> stages = MOD_STAGE_NANOS.get(modId);
		return stages != null ? new LinkedHashMap<>(stages) : Collections.<String, Long>emptyMap();
	}

	public static synchronized Map<String, Long> phases() {
		return new LinkedHashMap<>(PHASE_NANOS);
	}

	/** Human readable report for the log. */
	public static synchronized String summary() {
		Map<String, Long> totals = totalsByMod();
		long all = 0;

		for (long v : totals.values()) all += v;

		StringBuilder sb = new StringBuilder();
		sb.append(String.format(Locale.ENGLISH, "Fiber startup profile: %d mod(s) initialized in %s", totals.size(), ms(all)));

		for (Map.Entry<String, Long> phase : PHASE_NANOS.entrySet()) {
			sb.append(String.format(Locale.ENGLISH, "%n\t%-28s %s", phase.getKey(), ms(phase.getValue())));
		}

		for (Map.Entry<String, Long> e : totals.entrySet()) {
			StringBuilder detail = new StringBuilder();

			for (Map.Entry<String, Long> stage : MOD_STAGE_NANOS.get(e.getKey()).entrySet()) {
				if (detail.length() > 0) detail.append(", ");
				detail.append(stage.getKey()).append(' ').append(ms(stage.getValue()));
			}

			sb.append(String.format(Locale.ENGLISH, "%n\t- %-30s %9s  (%s)", displayName(e.getKey()), ms(e.getValue()), detail));
		}

		return sb.toString();
	}

	static String ms(long nanos) {
		return String.format(Locale.ENGLISH, "%.1f ms", nanos / 1e6);
	}

	private static String displayName(String modId) {
		try {
			ModContainer mod = FabricLoaderImpl.INSTANCE.getModContainer(modId).orElse(null);
			if (mod != null && !mod.getMetadata().getName().equals(modId)) return mod.getMetadata().getName() + " (" + modId + ")";
		} catch (RuntimeException e) {
			// loader not ready (tests)
		}

		return modId;
	}

	/** Test support. */
	static synchronized void reset() {
		MOD_STAGE_NANOS.clear();
		PHASE_NANOS.clear();
		summaryLogged = false;
	}
}
