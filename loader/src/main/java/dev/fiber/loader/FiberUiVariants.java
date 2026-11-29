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

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.VersionParsingException;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * The loader nests one fiber-ui variant per Minecraft API generation. Variants built for
 * other Minecraft versions are removed before mod resolution, so the resolver only ever sees
 * the matching one (if any) and never lists the others in error messages.
 */
public final class FiberUiVariants {
	public static final String MOD_ID = "fiber-ui";

	private FiberUiVariants() { }

	public static List<ModCandidateImpl> prune(List<ModCandidateImpl> candidates, String gameVersion) {
		Version game;

		try {
			game = Version.parse(gameVersion);
		} catch (VersionParsingException e) {
			return candidates;
		}

		Set<ModCandidateImpl> removed = Collections.newSetFromMap(new IdentityHashMap<>());

		for (ModCandidateImpl mod : candidates) {
			if (mod.getId().equals(MOD_ID) && !supports(mod, game)) removed.add(mod);
		}

		if (removed.isEmpty()) return candidates;

		// Disconnect removed mods; nested mods left without any parent go too (like ModResolver does after solving).
		Deque<ModCandidateImpl> queue = new ArrayDeque<>(removed);

		while (!queue.isEmpty()) {
			ModCandidateImpl mod = queue.poll();

			for (ModCandidateImpl child : new ArrayList<>(mod.getNestedMods())) {
				child.getParentMods().remove(mod);

				if (child.getParentMods().isEmpty() && removed.add(child)) queue.add(child);
			}

			for (ModCandidateImpl parent : mod.getParentMods()) {
				parent.getNestedMods().remove(mod);
			}
		}

		List<ModCandidateImpl> ret = new ArrayList<>(candidates.size());

		for (ModCandidateImpl mod : candidates) {
			if (!removed.contains(mod)) ret.add(mod);
		}

		Log.debug(LogCategory.DISCOVERY, "Fiber UI variants not matching Minecraft %s skipped: %d", gameVersion, removed.size());
		return ret;
	}

	private static boolean supports(ModCandidateImpl mod, Version game) {
		for (ModDependency dep : mod.getDependencies()) {
			if (dep.getKind() == ModDependency.Kind.DEPENDS && dep.getModId().equals("minecraft")) return dep.matches(game);
		}

		return true;
	}
}
