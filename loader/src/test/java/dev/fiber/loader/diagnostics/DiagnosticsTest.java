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

import java.lang.reflect.Method;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.game.GameProvider.BuiltinMod;
import net.fabricmc.loader.impl.metadata.BuiltinModMetadata;
import net.fabricmc.loader.impl.metadata.DependencyOverrides;
import net.fabricmc.loader.impl.metadata.ModDependencyImpl;
import net.fabricmc.loader.impl.metadata.VersionOverrides;

public class DiagnosticsTest {
	@BeforeEach
	public void reset() {
		StartupProfiler.reset();
	}

	// ---- startup profiler ----

	@Test
	public void profilerSumsStagesAndSortsSlowestFirst() {
		StartupProfiler.recordEntrypoint("main", "fast", 2_000_000);
		StartupProfiler.recordEntrypoint("main", "slow", 30_000_000);
		StartupProfiler.recordEntrypoint("client", "slow", 20_000_000);
		StartupProfiler.recordEntrypoint("client", "fast", 1_000_000);

		Map<String, Long> totals = StartupProfiler.totalsByMod();
		Assertions.assertEquals(Arrays.asList("slow", "fast"), new java.util.ArrayList<>(totals.keySet()));
		Assertions.assertEquals(50_000_000L, totals.get("slow"));
		Assertions.assertEquals(20_000_000L, StartupProfiler.stagesOf("slow").get("client"));
		Assertions.assertTrue(StartupProfiler.stagesOf("unknown").isEmpty());
	}

	@Test
	public void profilerSummaryListsEveryModAndPhase() {
		StartupProfiler.recordPhase("Mod discovery and resolution", 120_000_000);
		StartupProfiler.recordEntrypoint("main", "lithium", 12_340_000);
		StartupProfiler.recordEntrypoint("server", "fabric-api", 5_000_000);

		String summary = StartupProfiler.summary();
		Assertions.assertTrue(summary.startsWith("Fiber startup profile: 2 mod(s) initialized in 17.3 ms"), summary);
		Assertions.assertTrue(summary.contains("Mod discovery and resolution"), summary);
		Assertions.assertTrue(summary.contains("lithium") && summary.contains("12.3 ms") && summary.contains("main 12.3 ms"), summary);
	}

	// ---- mod warnings ----

	@Test
	public void conflictIsReportedOnceEvenIfDeclaredByBothMods() throws Exception {
		ModCandidateImpl a = mod("sodium", "Sodium", "0.6.0", dep(ModDependency.Kind.CONFLICTS, "optifabric", "*"));
		ModCandidateImpl b = mod("optifabric", "OptiFabric", "1.14.0", dep(ModDependency.Kind.CONFLICTS, "sodium", "*"));

		List<ModWarnings.Warning> warnings = ModWarnings.analyze(Arrays.asList(a, b));
		Assertions.assertEquals(1, warnings.size(), warnings.toString());
		Assertions.assertEquals("Sodium 0.6.0 conflicts with OptiFabric 1.14.0. Using both may cause crashes or bugs; consider removing one of them.",
				warnings.get(0).message);
	}

	@Test
	public void conflictOnlyForMatchingVersions() throws Exception {
		ModCandidateImpl a = mod("a", "A", "1.0.0", dep(ModDependency.Kind.CONFLICTS, "b", "<2.0.0"));
		ModCandidateImpl b = mod("b", "B", "2.1.0");
		Assertions.assertTrue(ModWarnings.analyze(Arrays.asList(a, b)).isEmpty());
	}

	@Test
	public void missingAndOutdatedRecommendations() throws Exception {
		ModCandidateImpl iris = mod("iris", "Iris", "1.8.0",
				dep(ModDependency.Kind.RECOMMENDS, "sodium", ">=0.6.0"),
				dep(ModDependency.Kind.RECOMMENDS, "modmenu", "*"));
		ModCandidateImpl sodium = mod("sodium", "Sodium", "0.5.11");

		List<ModWarnings.Warning> warnings = ModWarnings.analyze(Arrays.asList(iris, sodium));
		Assertions.assertEquals(2, warnings.size(), warnings.toString());
		Assertions.assertEquals("Iris 1.8.0 recommends Sodium (>=0.6.0), but version 0.5.11 is installed. Some of its features may not work.",
				warnings.get(0).message);
		Assertions.assertEquals("Iris 1.8.0 recommends modmenu, which is not installed. Some of its features may not work.",
				warnings.get(1).message);
	}

	@Test
	public void providedIdsSatisfyRecommendations() throws Exception {
		ModCandidateImpl a = mod("a", "A", "1.0.0", dep(ModDependency.Kind.RECOMMENDS, "fabricloader", "*"));
		Assertions.assertTrue(ModWarnings.analyze(Collections.singletonList(a)).stream().anyMatch(w -> w.key.contains("fabricloader")));
	}

	@Test
	public void ignoredWarningsArePersisted(@TempDir Path configDir) {
		Set<String> keys = new LinkedHashSet<>(Arrays.asList("conflicts:a:b", "recommends:c:d"));
		ModWarnings.writeIgnored(configDir, keys);
		Assertions.assertEquals(keys, ModWarnings.readIgnored(configDir));
		Assertions.assertTrue(ModWarnings.readIgnored(configDir.resolve("missing")).isEmpty());
	}

	private static ModDependency dep(ModDependency.Kind kind, String id, String range) throws Exception {
		return new ModDependencyImpl(kind, id, Collections.singletonList(range));
	}

	private static ModCandidateImpl mod(String id, String name, String version, ModDependency... deps) throws Exception {
		BuiltinModMetadata.Builder builder = new BuiltinModMetadata.Builder(id, version).setName(name);

		for (ModDependency d : deps) builder.addDependency(d);

		BuiltinMod builtin = new BuiltinMod(Collections.<Path>singletonList(Paths.get(".")), builder.build());
		Method create = ModCandidateImpl.class.getDeclaredMethod("createBuiltin", BuiltinMod.class, VersionOverrides.class, DependencyOverrides.class);
		create.setAccessible(true);
		return (ModCandidateImpl) create.invoke(null, builtin, new VersionOverrides(), new DependencyOverrides(Paths.get("missing")));
	}
}
