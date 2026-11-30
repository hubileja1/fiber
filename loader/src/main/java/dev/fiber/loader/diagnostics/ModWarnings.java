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

import java.awt.GraphicsEnvironment;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.UIManager;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.version.VersionPredicate;
import net.fabricmc.loader.impl.FabricLoaderImpl;
import net.fabricmc.loader.impl.discovery.ModCandidateImpl;
import net.fabricmc.loader.impl.game.GameProvider;
import net.fabricmc.loader.impl.util.SystemProperties;
import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Warnings about mod combinations that load but may not work well together.
 *
 * <p>Hard problems (a missing required mod, a {@code breaks} entry) already stop the game with
 * the loader's error window. This covers the soft ones, which otherwise only end up in the log:
 * mods declaring a {@code conflicts} entry against each other, and {@code recommends} entries
 * that are not satisfied. On the client they are shown in a dialog before the game starts;
 * the player can continue, continue and stop being warned about them, or quit.
 */
public final class ModWarnings {
	/** One warning, with a stable key used to remember "don't warn again". */
	public static final class Warning {
		public final String key;
		public final String message;

		Warning(String key, String message) {
			this.key = key;
			this.message = message;
		}

		@Override
		public String toString() {
			return message;
		}
	}

	static final String IGNORE_FILE = "fiber/ignored-warnings.txt";

	private ModWarnings() { }

	public static void check(List<ModCandidateImpl> selected, EnvType env, Path configDir) {
		List<Warning> warnings = analyze(selected);
		if (warnings.isEmpty()) return;

		StringBuilder log = new StringBuilder("Fiber found possible problems with the installed mods:");

		for (Warning w : warnings) log.append("\n\t- ").append(w.message);

		Log.warn(LogCategory.RESOLUTION, "%s", log);

		Set<String> ignored = readIgnored(configDir);
		List<Warning> toShow = new ArrayList<>();

		for (Warning w : warnings) {
			if (!ignored.contains(w.key)) toShow.add(w);
		}

		if (toShow.isEmpty() || !canShowDialog(env)) return;

		switch (showDialog(toShow)) {
		case QUIT:
			Log.info(LogCategory.GENERAL, "Start cancelled by the player after mod warnings");
			System.exit(0);
			break;
		case CONTINUE_AND_IGNORE:
			ignored.addAll(keys(toShow));
			writeIgnored(configDir, ignored);
			break;
		default:
			break;
		}
	}

	/** Pure analysis of the resolved mod set. */
	public static List<Warning> analyze(Collection<ModCandidateImpl> selected) {
		Map<String, ModCandidateImpl> byId = new HashMap<>();

		for (ModCandidateImpl mod : selected) {
			byId.put(mod.getId(), mod);

			for (String provided : mod.getProvides()) byId.put(provided, mod);
		}

		List<Warning> ret = new ArrayList<>();

		for (ModCandidateImpl mod : selected) {
			for (ModDependency dep : mod.getDependencies()) {
				ModCandidateImpl other = byId.get(dep.getModId());

				switch (dep.getKind()) {
				case CONFLICTS:
					// a conflict declared by both mods is reported once
					if (other != null && other != mod && dep.matches(other.getVersion()) && !hasKey(ret, "conflicts:" + other.getId() + ":" + mod.getId())) {
						ret.add(new Warning("conflicts:" + mod.getId() + ":" + other.getId(),
								String.format("%s conflicts with %s. Using both may cause crashes or bugs; consider removing one of them.",
										describe(mod), describe(other))));
					}

					break;
				case RECOMMENDS:
					if (other == null) {
						ret.add(new Warning("recommends:" + mod.getId() + ":" + dep.getModId(),
								String.format("%s recommends %s%s, which is not installed. Some of its features may not work.",
										describe(mod), dep.getModId(), requirement(dep))));
					} else if (!dep.matches(other.getVersion()) && !isFiberModMenuApi(other, dep)) {
						ret.add(new Warning("recommends:" + mod.getId() + ":" + dep.getModId() + ":" + other.getVersion().getFriendlyString(),
								String.format("%s recommends %s%s, but version %s is installed. Some of its features may not work.",
										describe(mod), name(other), requirement(dep), other.getVersion().getFriendlyString())));
					}

					break;
				default:
					break;
				}
			}
		}

		return ret;
	}

	private static boolean hasKey(List<Warning> warnings, String key) {
		for (Warning w : warnings) {
			if (w.key.equals(key)) return true;
		}

		return false;
	}

	private static String describe(ModCandidateImpl mod) {
		return name(mod) + " " + mod.getVersion().getFriendlyString();
	}

	/**
	 * Fiber's built-in Mod Menu API ({@code fiber-modmenu-api}, provides {@code modmenu}) has its own
	 * version number, so a "recommends modmenu >= 13" never matches it although the API that mods call
	 * is there. Such a warning would only confuse players.
	 */
	private static boolean isFiberModMenuApi(ModCandidateImpl provider, ModDependency dep) {
		return FIBER_MODMENU_API.equals(provider.getId()) && !FIBER_MODMENU_API.equals(dep.getModId());
	}

	private static final String FIBER_MODMENU_API = "fiber-modmenu-api";

	private static String name(ModCandidateImpl mod) {
		String name = mod.getMetadata().getName();
		return name != null && !name.isEmpty() ? name : mod.getId();
	}

	private static String requirement(ModDependency dep) {
		List<String> parts = new ArrayList<>();

		for (VersionPredicate p : dep.getVersionRequirements()) {
			String s = p.toString();
			if (!s.equals("*")) parts.add(s);
		}

		return parts.isEmpty() ? "" : " (" + String.join(" or ", parts) + ")";
	}

	private enum Choice { CONTINUE, CONTINUE_AND_IGNORE, QUIT }

	private static boolean canShowDialog(EnvType env) {
		if (env != EnvType.CLIENT) return false;
		if (System.getenv("CI") != null || SystemProperties.isSet(SystemProperties.NO_GUI)) return false;
		if (GraphicsEnvironment.isHeadless()) return false;

		GameProvider provider = FabricLoaderImpl.INSTANCE.tryGetGameProvider();
		return provider == null || provider.hasAwtSupport(); // macOS: AWT can't run next to the game window
	}

	private static Choice showDialog(List<Warning> warnings) {
		try {
			UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
		} catch (Exception e) {
			// default look and feel is fine
		}

		StringBuilder text = new StringBuilder();

		for (Warning w : warnings) text.append("• ").append(w.message).append("\n\n");

		JTextArea area = new JTextArea(text.toString().trim());
		area.setEditable(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setColumns(60);
		area.setRows(Math.min(12, 2 + warnings.size() * 3));
		area.setOpaque(false);

		Object[] options = {"Continue", "Continue, don't warn again", "Quit"};
		int choice = JOptionPane.showOptionDialog(null,
				new Object[] {"Some of your mods may not work well together:", new JScrollPane(area)},
				"Fiber: mod warnings", JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);

		if (choice == 1) return Choice.CONTINUE_AND_IGNORE;
		if (choice == 2) return Choice.QUIT;
		return Choice.CONTINUE; // also when the dialog is closed
	}

	private static Set<String> keys(List<Warning> warnings) {
		Set<String> ret = new LinkedHashSet<>();

		for (Warning w : warnings) ret.add(w.key);

		return ret;
	}

	static Set<String> readIgnored(Path configDir) {
		Set<String> ret = new LinkedHashSet<>();
		Path file = configDir.resolve(IGNORE_FILE);
		if (!Files.isRegularFile(file)) return ret;

		try {
			for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\r?\n")) {
				line = line.trim();
				if (!line.isEmpty() && !line.startsWith("#")) ret.add(line);
			}
		} catch (IOException e) {
			Log.warn(LogCategory.GENERAL, "Could not read %s: %s", file, e);
		}

		return ret;
	}

	static void writeIgnored(Path configDir, Set<String> keys) {
		Path file = configDir.resolve(IGNORE_FILE);
		StringBuilder sb = new StringBuilder("# Mod warnings Fiber does not show again. Delete this file to see them again.\n");

		for (String k : keys) sb.append(k).append('\n');

		try {
			Files.createDirectories(file.getParent());
			Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			Log.warn(LogCategory.GENERAL, "Could not write %s: %s", file, e);
		}
	}
}
