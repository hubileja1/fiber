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

package dev.fiber.loader.api;

import java.util.Map;

import dev.fiber.loader.diagnostics.StartupProfiler;

/**
 * Read-only access to Fiber's startup profile, e.g. for the mod list.
 * All times are wall-clock nanoseconds spent in a mod's entrypoints.
 */
public final class StartupTimes {
	private StartupTimes() { }

	/** Total startup time per mod id, slowest first. Mods without entrypoints are absent. */
	public static Map<String, Long> byMod() {
		return StartupProfiler.totalsByMod();
	}

	/** Time per entrypoint stage ("preLaunch", "main", "client", "server") for one mod. */
	public static Map<String, Long> stagesOf(String modId) {
		return StartupProfiler.stagesOf(modId);
	}

	/** Loader phases such as mod discovery or Mixin setup. */
	public static Map<String, Long> loaderPhases() {
		return StartupProfiler.phases();
	}
}
