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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Guesses which mod most likely caused a crash.
 *
 * <p>Evidence, strongest first:
 * <ul>
 * <li>a Mixin config or "from mod" named in an exception message (failed Mixin application),</li>
 * <li>stack frames in methods a Mixin added to a game class: Fabric's Mixin names injected
 * handlers {@code <kind>$<id>$<modid>$<method>}, and merged methods carry {@code @MixinMerged},</li>
 * <li>stack frames in classes that belong to a mod's jar.</li>
 * </ul>
 * Frames near the top of the stack count more. Fabric API modules are down-weighted: they
 * usually only dispatch events to the mod that actually failed.
 */
public final class CrashAnalyzer {
	public static final String SECTION_HEADER = "---- Fiber crash analysis ----";

	/** Mod ids that are never blamed: the game, the runtime and the loader itself. */
	static final Set<String> NEVER_BLAME = new HashSet<>(Arrays.asList("minecraft", "java", "fabricloader", "fiber", "mixinextras"));

	private static final Pattern MIXIN_HANDLER = Pattern.compile("^[a-zA-Z]+\\$[a-zA-Z0-9]+\\$([a-z][a-z0-9_\\-]{1,63})\\$.+");
	private static final Pattern MIXIN_CONFIG = Pattern.compile("([A-Za-z0-9_\\-.]+\\.json)(?::([\\w.$]+))?");
	private static final Pattern FROM_MOD = Pattern.compile("from mod ([a-z][a-z0-9_\\-]{1,63})");
	// Frames may carry class loader / module prefixes: "knot//", "app//", "java.base/".
	private static final Pattern TEXT_FRAME = Pattern.compile("^\\s*at\\s+(?:[^\\s/(]*/)*([\\w.$]+)\\.([\\w$<>\\-]+)\\(");
	private static final Pattern TEXT_MESSAGE = Pattern.compile("^(?:Caused by: |Suppressed: |\\s*)?([\\w.$]+(?:Exception|Error|Throwable)[\\w$]*)(?::\\s*(.*))?$");

	private static final double CONFIG_IN_MESSAGE = 100;
	private static final double MIXIN_FRAME = 60;
	private static final double CODE_FRAME = 30;
	private static final double LIKELY_THRESHOLD = 15;

	/** What the analyzer needs to know about the installed mods. */
	public interface ModIndex {
		/** Mod owning the class (from its jar), or null. */
		String modForClass(String className);

		/** Mod owning the Mixin config file, or null. */
		String modForMixinConfig(String configFile);

		/** Mixin class that added {@code method} to {@code className} (from {@code @MixinMerged}), or null. */
		String mixinForMethod(String className, String method);

		/** Display info, or null for unknown ids. */
		ModInfo info(String modId);
	}

	public static final class ModInfo {
		public final String id;
		public final String name;
		public final String version;
		public final String issues;

		public ModInfo(String id, String name, String version, String issues) {
			this.id = id;
			this.name = name;
			this.version = version;
			this.issues = issues;
		}
	}

	public static final class Suspect {
		public final ModInfo mod;
		public final double score;
		public final List<String> reasons;

		Suspect(ModInfo mod, double score, List<String> reasons) {
			this.mod = mod;
			this.score = score;
			this.reasons = reasons;
		}
	}

	private static final class Frame {
		final String className;
		final String method;

		Frame(String className, String method) {
			this.className = className;
			this.method = method;
		}
	}

	private CrashAnalyzer() { }

	/** Analyses a live exception (including causes and suppressed exceptions). */
	public static List<Suspect> analyze(Throwable t, ModIndex index) {
		List<Frame> frames = new ArrayList<>();
		List<String> messages = new ArrayList<>();
		collect(t, frames, messages, Collections.newSetFromMap(new IdentityHashMap<>()));
		return score(frames, messages, index);
	}

	/** Analyses a stack trace in text form, e.g. from a crash report file. */
	public static List<Suspect> analyzeText(String text, ModIndex index) {
		List<Frame> frames = new ArrayList<>();
		List<String> messages = new ArrayList<>();

		for (String line : text.split("\r?\n")) {
			Matcher m = TEXT_FRAME.matcher(line);

			if (m.find()) {
				frames.add(new Frame(m.group(1), m.group(2)));
				continue;
			}

			Matcher msg = TEXT_MESSAGE.matcher(line.trim());
			if (msg.matches() && msg.group(2) != null) messages.add(msg.group(2));
		}

		return score(frames, messages, index);
	}

	private static void collect(Throwable t, List<Frame> frames, List<String> messages, Set<Throwable> seen) {
		if (t == null || !seen.add(t)) return;

		if (t.getMessage() != null) messages.add(t.getMessage());

		for (StackTraceElement e : t.getStackTrace()) frames.add(new Frame(e.getClassName(), e.getMethodName()));

		for (Throwable s : t.getSuppressed()) collect(s, frames, messages, seen);

		collect(t.getCause(), frames, messages, seen);
	}

	private static List<Suspect> score(List<Frame> frames, List<String> messages, ModIndex index) {
		Map<String, Double> scores = new LinkedHashMap<>();
		Map<String, Set<String>> reasons = new LinkedHashMap<>();

		for (String message : messages) {
			Matcher config = MIXIN_CONFIG.matcher(message);

			while (config.find()) {
				String mod = safe(() -> index.modForMixinConfig(config.group(1)));

				if (mod != null) {
					add(scores, reasons, mod, CONFIG_IN_MESSAGE, "the error names its Mixin config " + config.group(1)
							+ (config.group(2) != null ? " (" + config.group(2) + ")" : ""));
				}
			}

			Matcher fromMod = FROM_MOD.matcher(message);

			while (fromMod.find()) {
				String mod = fromMod.group(1);
				if (safe(() -> index.info(mod)) != null) add(scores, reasons, mod, CONFIG_IN_MESSAGE, "the error says it comes from this mod");
			}
		}

		Map<String, String> classOwner = new LinkedHashMap<>();

		for (int depth = 0; depth < frames.size(); depth++) {
			Frame f = frames.get(depth);
			double weight = 1.0 / (1 + 0.1 * depth);
			String where = f.className + "." + f.method;

			Matcher handler = MIXIN_HANDLER.matcher(f.method);
			String mixinMod = null;

			if (handler.matches() && safe(() -> index.info(handler.group(1))) != null) {
				mixinMod = handler.group(1);
				add(scores, reasons, mixinMod, MIXIN_FRAME * weight, "its Mixin " + f.method + " runs inside " + f.className);
			} else {
				String mixin = safe(() -> index.mixinForMethod(f.className, f.method));

				if (mixin != null) {
					mixinMod = safe(() -> index.modForClass(mixin));
					if (mixinMod != null) add(scores, reasons, mixinMod, MIXIN_FRAME * weight, "its Mixin " + mixin + " changed " + where);
				}
			}

			if (!classOwner.containsKey(f.className)) classOwner.put(f.className, safe(() -> index.modForClass(f.className)));

			String owner = classOwner.get(f.className);

			if (owner != null && !owner.equals(mixinMod)) {
				add(scores, reasons, owner, CODE_FRAME * weight, "the crash passes through its code " + where);
			}
		}

		List<Suspect> ret = new ArrayList<>();

		for (Map.Entry<String, Double> e : scores.entrySet()) {
			String id = e.getKey();
			if (NEVER_BLAME.contains(id)) continue;

			double score = e.getValue();
			if (isFabricApiModule(id)) score *= 0.3;

			ModInfo info = safe(() -> index.info(id));
			if (info == null) info = new ModInfo(id, id, null, null);

			ret.add(new Suspect(info, score, new ArrayList<>(reasons.get(id))));
		}

		ret.sort((a, b) -> Double.compare(b.score, a.score));
		return ret;
	}

	static boolean isFabricApiModule(String id) {
		return id.equals("fabric-api") || id.equals("fabric") || id.startsWith("fabric-") && !id.equals("fabric-language-kotlin");
	}

	private static void add(Map<String, Double> scores, Map<String, Set<String>> reasons, String mod, double score, String reason) {
		Double old = scores.get(mod);
		scores.put(mod, (old != null ? old : 0) + score);
		Set<String> r = reasons.get(mod);

		if (r == null) {
			r = new LinkedHashSet<>();
			reasons.put(mod, r);
		}

		r.add(reason);
	}

	private interface Lookup<T> {
		T get();
	}

	/** The index touches class loaders and jars while the game is crashing: never let it throw. */
	private static <T> T safe(Lookup<T> lookup) {
		try {
			return lookup.get();
		} catch (Throwable t) {
			return null;
		}
	}

	/** Report section, placed at the top of crash reports. */
	public static String format(List<Suspect> suspects) {
		StringBuilder sb = new StringBuilder(SECTION_HEADER).append('\n');

		if (suspects.isEmpty() || suspects.get(0).score < LIKELY_THRESHOLD) {
			sb.append("No mod could be identified as the cause. The crash is probably in Minecraft itself,\n");
			sb.append("a library, or a mod that is not on the stack (for example through a data or resource pack).\n");
		} else {
			Suspect top = suspects.get(0);
			sb.append("Likely cause: ").append(label(top.mod)).append('\n');
			appendReasons(sb, top);
			if (top.mod.issues != null) sb.append("  Report the crash to: ").append(top.mod.issues).append('\n');

			for (int i = 1; i < suspects.size() && i < 4; i++) {
				Suspect s = suspects.get(i);
				if (s.score < LIKELY_THRESHOLD / 3) break;
				sb.append(i == 1 ? "Also involved: " : "               ").append(label(s.mod)).append('\n');
			}
		}

		sb.append("This is an automatic guess based on the stack trace below.\n");
		return sb.toString();
	}

	/** One line for logs and error dialogs, or null if nothing stands out. */
	public static String summaryLine(List<Suspect> suspects) {
		if (suspects.isEmpty() || suspects.get(0).score < LIKELY_THRESHOLD) return null;
		Suspect top = suspects.get(0);
		String reason = top.reasons.isEmpty() ? "" : ": " + top.reasons.get(0);
		return String.format(Locale.ENGLISH, "Likely cause: %s%s", label(top.mod), reason);
	}

	private static void appendReasons(StringBuilder sb, Suspect s) {
		int n = 0;

		for (String r : s.reasons) {
			if (n++ == 3) {
				sb.append("  - ...\n");
				break;
			}

			sb.append("  - ").append(r).append('\n');
		}
	}

	private static String label(ModInfo mod) {
		String name = mod.name != null && !mod.name.equals(mod.id) ? mod.name + " (" + mod.id + ")" : mod.id;
		return mod.version != null ? name + " " + mod.version : name;
	}
}
