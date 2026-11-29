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

package dev.fiber.client.ui;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.Person;

/** What the mod list shows about one mod. */
public final class ModInfo {
	public final String id;
	public final String name;
	public final String version;
	public final String description;
	public final List<String> authors;
	public final String license;
	/** label -> URL, e.g. "Website", "Source", "Issues". */
	public final Map<String, String> links;
	/** Builtin (Minecraft, Java, loader) or nested inside another mod. */
	public final boolean library;
	public final String parentId;
	public final List<ModInfo> children = new ArrayList<>();
	private final ModContainer container;

	private ModInfo(ModContainer c) {
		ModMetadata m = c.getMetadata();
		this.container = c;
		this.id = m.getId();
		this.name = m.getName() != null && !m.getName().isEmpty() ? m.getName() : m.getId();
		this.version = m.getVersion().getFriendlyString();
		this.description = m.getDescription() != null ? m.getDescription().trim() : "";
		List<String> a = new ArrayList<>();

		for (Person p : m.getAuthors()) a.add(p.getName());

		this.authors = Collections.unmodifiableList(a);
		this.license = String.join(", ", m.getLicense());
		Map<String, String> l = new LinkedHashMap<>();
		link(l, "Website", m.getContact().get("homepage"));
		link(l, "Source", m.getContact().get("sources"));
		link(l, "Issues", m.getContact().get("issues"));
		link(l, "Discord", m.getContact().get("discord"));
		this.links = Collections.unmodifiableMap(l);
		Optional<ModContainer> parent = c.getContainingMod();
		this.parentId = parent.map(p -> p.getMetadata().getId()).orElse(null);
		this.library = m.getType().equals("builtin") || parentId != null;
	}

	private static void link(Map<String, String> map, String label, Optional<String> url) {
		if (url.isPresent() && Platform.isWebLink(url.get())) map.put(label, url.get());
	}

	/** Total startup time in nanoseconds (entrypoints + Mixins), including nested mods. */
	public long startupNanos() {
		Long own = startupTimes("byMod", null).get(id);
		long sum = own != null ? own : 0;

		for (ModInfo c : children) sum += c.startupNanos();

		return sum;
	}

	public Map<String, Long> stages() {
		return startupTimes("stagesOf", id);
	}

	/**
	 * Reads Fiber's startup profile (dev.fiber.loader.api.StartupTimes). Reflective so this
	 * module does not need the loader at compile time; empty if the API is unavailable.
	 */
	@SuppressWarnings("unchecked")
	private static Map<String, Long> startupTimes(String method, String arg) {
		try {
			Class<?> api = Class.forName("dev.fiber.loader.api.StartupTimes");
			Object r = arg == null ? api.getMethod(method).invoke(null) : api.getMethod(method, String.class).invoke(null, arg);
			return (Map<String, Long>) r;
		} catch (ReflectiveOperationException | RuntimeException e) {
			return Collections.emptyMap();
		}
	}

	/** Icon PNG bytes from the mod's jar, or null. */
	public byte[] iconPng(int size) {
		try {
			Optional<String> path = container.getMetadata().getIconPath(size);
			if (!path.isPresent()) return null;
			Optional<Path> file = container.findPath(path.get());
			return file.isPresent() ? Files.readAllBytes(file.get()) : null;
		} catch (IOException | RuntimeException e) {
			return null;
		}
	}

	public boolean matches(String query) {
		if (query.isEmpty()) return true;
		String q = query.toLowerCase(Locale.ROOT);

		if (name.toLowerCase(Locale.ROOT).contains(q) || id.contains(q) || description.toLowerCase(Locale.ROOT).contains(q)) return true;

		for (String a : authors) {
			if (a.toLowerCase(Locale.ROOT).contains(q)) return true;
		}

		return false;
	}

	/** All mods except Fiber's own UI internals; nested mods are attached to their parent. */
	public static List<ModInfo> all() {
		Map<String, ModInfo> byId = new LinkedHashMap<>();

		for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
			String id = c.getMetadata().getId();
			if (id.startsWith("fiber-ui") || id.equals("fiber-modmenu-api")) continue;
			byId.put(id, new ModInfo(c));
		}

		for (ModInfo m : byId.values()) {
			if (m.parentId != null && byId.containsKey(m.parentId)) byId.get(m.parentId).children.add(m);
		}

		List<ModInfo> list = new ArrayList<>(byId.values());
		list.sort((a, b) -> a.name.compareToIgnoreCase(b.name));
		return list;
	}
}
