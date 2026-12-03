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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import net.fabricmc.loader.api.FabricLoader;

/**
 * Fiber's mod list: search, details, icons, authors, links, startup times and the mod's
 * config screen (Mod Menu API). Version independent: it draws through {@link Gfx} and gets
 * input as plain values from the version-specific screen class.
 */
public final class ModList {
	/** What the version-specific screen provides. */
	public interface Host {
		void close();

		boolean hasConfig(String modId);

		void openConfig(String modId);
	}

	// The list's own key ids (GLFW values). Screens translate the game's key codes with
	// listKey(): 26.3 switched Minecraft's InputConstants to SDL codes.
	private static final int KEY_ESCAPE = 256;
	private static final int KEY_ENTER = 257;
	private static final int KEY_BACKSPACE = 259;
	private static final int KEY_DOWN = 264;
	private static final int KEY_UP = 265;
	private static final int KEY_PAGE_UP = 266;
	private static final int KEY_PAGE_DOWN = 267;

	/**
	 * Maps a key code of the running game to the list's key ids. Callers pass the
	 * {@code InputConstants} values of their Minecraft version (compile-time constants).
	 */
	public static int listKey(int key, int escape, int enter, int backspace, int down, int up, int pageUp, int pageDown) {
		if (key == escape) return KEY_ESCAPE;
		if (key == enter) return KEY_ENTER;
		if (key == backspace) return KEY_BACKSPACE;
		if (key == down) return KEY_DOWN;
		if (key == up) return KEY_UP;
		if (key == pageUp) return KEY_PAGE_UP;
		if (key == pageDown) return KEY_PAGE_DOWN;
		return -1;
	}

	private static final int PAD = 8;
	private static final int HEADER = 34;
	private static final int FOOTER = 30;
	private static final int ROW = 30;
	private static final int BUTTON_H = 18;

	private final Host host;
	private final List<ModInfo> all = ModInfo.all();
	private final List<ModInfo> shown = new ArrayList<>();
	private final List<Button> buttons = new ArrayList<>();
	private String query = "";
	private boolean showLibraries;
	private boolean sortByTime;
	private ModInfo selected;
	private int scroll;
	private int width;
	private int height;

	private static final class Button {
		final int x0, y0, x1, y1;
		final Runnable action;

		Button(int x0, int y0, int x1, int y1, Runnable action) {
			this.x0 = x0;
			this.y0 = y0;
			this.x1 = x1;
			this.y1 = y1;
			this.action = action;
		}

		boolean contains(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

	public ModList(Host host) {
		this.host = host;
		refilter();
		if (!shown.isEmpty()) selected = shown.get(0);

		int withConfig = 0;

		for (ModInfo m : all) {
			if (host.hasConfig(m.id)) withConfig++;
		}

		UiTest.reportModList(all.size(), withConfig);
	}

	public String title() {
		return "Mods";
	}

	// ---- layout ----

	private int listWidth() {
		return Math.max(150, Math.min(240, (int) (width * 0.38)));
	}

	private int listTop() {
		return HEADER + 4;
	}

	private int listBottom() {
		return height - FOOTER - 4;
	}

	private void refilter() {
		shown.clear();

		for (ModInfo m : all) {
			boolean visible = showLibraries || !m.library;
			// A search also finds libraries, so nothing is hidden from it.
			if ((visible || !query.isEmpty()) && m.matches(query)) shown.add(m);
		}

		if (sortByTime) shown.sort((a, b) -> Long.compare(b.startupNanos(), a.startupNanos()));
		clampScroll();
	}

	private void clampScroll() {
		int max = Math.max(0, shown.size() * ROW - (listBottom() - listTop()));
		scroll = Math.max(0, Math.min(scroll, max));
	}

	// ---- rendering ----

	public void render(Gfx g, int mouseX, int mouseY) {
		width = g.width();
		height = g.height();
		clampScroll();
		buttons.clear();

		g.fill(0, 0, width, height, Theme.BACKGROUND);
		renderHeader(g, mouseX, mouseY);
		renderList(g, mouseX, mouseY);
		renderDetails(g, mouseX, mouseY);
		renderFooter(g, mouseX, mouseY);
	}

	private void renderHeader(Gfx g, int mx, int my) {
		int lw = listWidth();
		g.text("Mods", PAD, 8, Theme.TEXT);
		int count = 0;

		for (ModInfo m : all) {
			if (!m.library) count++;
		}

		g.text(count + " installed", PAD + g.textWidth("Mods") + 8, 8, Theme.TEXT_DIM);

		// search field
		int sy = 20;
		g.fill(PAD, sy, PAD + lw, sy + 12, Theme.SURFACE);
		g.fill(PAD, sy + 11, PAD + lw, sy + 12, Theme.CYAN);
		// the field always takes typed text, so the caret always blinks
		boolean caret = System.currentTimeMillis() / 500 % 2 == 0;
		if (query.isEmpty()) {
			if (caret) g.text("_", PAD + 3, sy + 2, Theme.TEXT);
			g.text(fit(g, "Search mods... (just type)", lw - 16), PAD + 3 + g.textWidth("_") + 2, sy + 2, Theme.TEXT_DIM);
		} else {
			g.text(fit(g, query, lw - 10) + (caret ? "_" : ""), PAD + 3, sy + 2, Theme.TEXT);
		}

		int x1 = width - PAD;
		x1 = button(g, mx, my, x1, 18, "Sort: " + (sortByTime ? "Load time" : "Name"), () -> {
			sortByTime = !sortByTime;
			refilter();
		}) - 4;
		button(g, mx, my, x1, 18, "Libraries: " + (showLibraries ? "Shown" : "Hidden"), () -> {
			showLibraries = !showLibraries;
			refilter();
		});
	}

	/** Right-aligned button ending at x1; returns its left edge. */
	private int button(Gfx g, int mx, int my, int x1, int y, String label, Runnable action) {
		int w = g.textWidth(label) + 12;
		drawButton(g, mx, my, x1 - w, y, x1, label, action);
		return x1 - w;
	}

	private void drawButton(Gfx g, int mx, int my, int x0, int y, int x1, String label, Runnable action) {
		Button b = new Button(x0, y, x1, y + BUTTON_H - 4, action);
		buttons.add(b);
		boolean hover = b.contains(mx, my);
		g.fill(x0, y, x1, y + BUTTON_H - 4, hover ? Theme.SURFACE_HOVER : Theme.SURFACE);
		g.fill(x0, y + BUTTON_H - 5, x1, y + BUTTON_H - 4, hover ? Theme.VIOLET : Theme.BORDER);
		g.text(label, x0 + (x1 - x0 - g.textWidth(label)) / 2, y + 3, Theme.TEXT);
	}

	private void renderList(Gfx g, int mx, int my) {
		int lw = listWidth();
		int top = listTop();
		int bottom = listBottom();
		g.fill(PAD, top, PAD + lw, bottom, Theme.SURFACE);
		g.scissor(PAD, top, PAD + lw, bottom);

		for (int i = 0; i < shown.size(); i++) {
			int y = top + i * ROW - scroll;
			if (y + ROW < top || y > bottom) continue;
			ModInfo m = shown.get(i);
			boolean hover = mx >= PAD && mx < PAD + lw && my >= Math.max(top, y) && my < Math.min(bottom, y + ROW);

			if (m == selected) {
				g.fill(PAD, y, PAD + lw, y + ROW, Theme.SURFACE_HOVER);
				g.fill(PAD, y, PAD + 2, y + ROW, Theme.CYAN);
			} else if (hover) {
				g.fill(PAD, y, PAD + lw, y + ROW, Theme.SURFACE_HOVER);
			}

			icon(g, m, PAD + 5, y + 3, 24);
			int tx = PAD + 34;
			g.text(fit(g, m.name, lw - 40), tx, y + 5, Theme.TEXT);
			String sub = m.version;
			long t = m.startupNanos();
			if (t > 0) sub += "  " + ms(t);
			if (m.library) sub += "  library";
			g.text(fit(g, sub, lw - 40), tx, y + 16, Theme.TEXT_DIM);
		}

		g.noScissor();

		if (shown.isEmpty()) g.text("No mods match", PAD + 6, top + 6, Theme.TEXT_DIM);
	}

	private void renderDetails(Gfx g, int mx, int my) {
		ModInfo m = selected;
		if (m == null) return;

		int x = PAD * 2 + listWidth() + 4;
		int right = width - PAD;
		int y = listTop();
		int w = right - x;
		g.fill(x - 4, y, right, listBottom(), Theme.SURFACE);

		icon(g, m, x + 2, y + 4, 40);
		int tx = x + 50;
		g.text(fit(g, m.name, w - 54), tx, y + 6, Theme.TEXT);
		g.text(fit(g, m.id + "  " + m.version, w - 54), tx, y + 18, Theme.TEXT_DIM);

		if (!m.authors.isEmpty()) g.text(fit(g, "By " + String.join(", ", m.authors), w - 54), tx, y + 30, Theme.TEXT_DIM);

		y += 50;
		long t = m.startupNanos();

		if (t > 0) {
			StringBuilder sb = new StringBuilder("Startup: ").append(ms(t));
			Map<String, Long> stages = m.stages();

			if (!stages.isEmpty()) {
				List<String> parts = new ArrayList<>();

				for (Map.Entry<String, Long> e : stages.entrySet()) parts.add(e.getKey() + " " + ms(e.getValue()));

				sb.append(" (").append(String.join(", ", parts)).append(')');
			}

			if (!m.children.isEmpty()) sb.append(", with modules");
			g.text(fit(g, sb.toString(), w - 8), x + 2, y, Theme.CYAN);
			y += 12;
		}

		if (!m.license.isEmpty()) {
			g.text(fit(g, "License: " + m.license, w - 8), x + 2, y, Theme.TEXT_DIM);
			y += 12;
		}

		if (!m.children.isEmpty()) {
			g.text("Includes " + m.children.size() + " module" + (m.children.size() == 1 ? "" : "s"), x + 2, y, Theme.TEXT_DIM);
			y += 12;
		}

		y += 4;
		int bottomLimit = listBottom() - (m.links.isEmpty() && !host.hasConfig(m.id) ? 4 : 24);

		for (String line : wrap(g, m.description.isEmpty() ? "No description." : m.description, w - 8)) {
			if (y + g.lineHeight() > bottomLimit) break;
			g.text(line, x + 2, y, Theme.TEXT);
			y += g.lineHeight() + 1;
		}

		// action row at the bottom of the panel
		int by = listBottom() - 20;
		int bx = x + 2;

		if (host.hasConfig(m.id)) {
			String label = "Config";
			int bw = g.textWidth(label) + 14;
			drawButton(g, mx, my, bx, by, bx + bw, label, () -> host.openConfig(m.id));
			bx += bw + 4;
		}

		for (Map.Entry<String, String> link : m.links.entrySet()) {
			int bw = g.textWidth(link.getKey()) + 14;
			if (bx + bw > right - 4) break;
			String url = link.getValue();
			drawButton(g, mx, my, bx, by, bx + bw, link.getKey(), () -> Platform.open(url));
			bx += bw + 4;
		}
	}

	private void renderFooter(Gfx g, int mx, int my) {
		int y = height - FOOTER + 8;
		int x1 = button(g, mx, my, width - PAD, y, "Done", host::close) - 4;
		button(g, mx, my, x1, y, "Open mods folder", () -> Platform.open(FabricLoader.getInstance().getGameDir().resolve("mods").toString()));
		g.text("Fiber " + FabricLoader.getInstance().getModContainer("fiber").map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse(""),
				PAD, y + 3, Theme.TEXT_DIM);
	}

	private void icon(Gfx g, ModInfo m, int x, int y, int size) {
		Tex tex = UiAssets.external("icon/" + m.id.replaceAll("[^a-z0-9_.-]", "_"), () -> m.iconPng(64));

		if (tex != null) {
			g.imageScaled(tex, x, y, size, size, 0xFFFFFFFF);
			return;
		}

		// no icon: initial on a tile in the brand gradient
		g.fill(x, y, x + size, y + size, Theme.lerp(Theme.CYAN, Theme.VIOLET, (Math.abs(m.id.hashCode()) % 100) / 100f));
		String letter = m.name.substring(0, 1).toUpperCase(Locale.ROOT);
		g.text(letter, x + (size - g.textWidth(letter)) / 2, y + (size - g.lineHeight()) / 2 + 1, Theme.BACKGROUND);
	}

	// ---- input ----

	/** @param primary the left mouse button (its number differs between Minecraft versions) */
	public boolean mouseClicked(double x, double y, boolean primary) {
		if (!primary) return false;

		for (Button b : new ArrayList<>(buttons)) {
			if (b.contains(x, y)) {
				if (UiTest.ENABLED) System.out.println("[Fiber UI test] mod list button clicked at " + (int) x + "," + (int) y);
				b.action.run();
				return true;
			}
		}

		int lw = listWidth();

		if (x >= PAD && x < PAD + lw && y >= listTop() && y < listBottom()) {
			int index = (int) ((y - listTop() + scroll) / ROW);

			if (index >= 0 && index < shown.size()) {
				selected = shown.get(index);
				if (UiTest.ENABLED) System.out.println("[Fiber UI test] mod list selected " + selected.id);
				return true;
			}
		}

		return false;
	}

	public boolean mouseScrolled(double x, double y, double amount) {
		if (x < PAD + listWidth()) {
			scroll -= (int) Math.round(amount * ROW);
			clampScroll();
			return true;
		}

		return false;
	}

	/** @return true if handled */
	public boolean keyPressed(int key) {
		if (UiTest.ENABLED && key >= 0) System.out.println("[Fiber UI test] mod list key " + key);
		switch (key) {
		case KEY_ESCAPE:
			if (!query.isEmpty()) {
				query = "";
				refilter();
			} else {
				host.close();
			}

			return true;
		case KEY_BACKSPACE:
			if (!query.isEmpty()) {
				query = query.substring(0, query.length() - 1);
				refilter();
			}

			return true;
		case KEY_DOWN:
		case KEY_UP:
		case KEY_PAGE_DOWN:
		case KEY_PAGE_UP:
			moveSelection(key == KEY_DOWN ? 1 : key == KEY_UP ? -1 : key == KEY_PAGE_DOWN ? 8 : -8);
			return true;
		case KEY_ENTER:
			if (selected != null && host.hasConfig(selected.id)) host.openConfig(selected.id);
			return true;
		default:
			return false;
		}
	}

	public boolean charTyped(int codepoint) {
		if (codepoint < 32 || query.length() >= 64) return false;
		query += new String(Character.toChars(codepoint));
		refilter();
		if (!shown.isEmpty() && (selected == null || !shown.contains(selected))) selected = shown.get(0);
		return true;
	}

	private void moveSelection(int delta) {
		if (shown.isEmpty()) return;
		int i = Math.max(0, Math.min(shown.size() - 1, shown.indexOf(selected) + delta));
		selected = shown.get(i);
		int y = i * ROW;
		int visible = listBottom() - listTop();
		if (y < scroll) scroll = y;
		if (y + ROW > scroll + visible) scroll = y + ROW - visible;
	}

	// ---- text helpers ----

	static String ms(long nanos) {
		double ms = nanos / 1e6;
		return ms >= 1000 ? String.format(Locale.ENGLISH, "%.2f s", ms / 1000) : String.format(Locale.ENGLISH, "%.1f ms", ms);
	}

	private static String fit(Gfx g, String s, int width) {
		if (g.textWidth(s) <= width) return s;
		String dots = "...";

		while (!s.isEmpty() && g.textWidth(s + dots) > width) s = s.substring(0, s.length() - 1);

		return s + dots;
	}

	private static List<String> wrap(Gfx g, String text, int width) {
		List<String> lines = new ArrayList<>();

		for (String paragraph : text.split("\n")) {
			StringBuilder line = new StringBuilder();

			for (String word : paragraph.split(" ")) {
				String candidate = line.length() == 0 ? word : line + " " + word;

				if (g.textWidth(candidate) <= width) {
					line.setLength(0);
					line.append(candidate);
				} else {
					if (line.length() > 0) lines.add(line.toString());
					line.setLength(0);
					line.append(fit(g, word, width));
				}
			}

			lines.add(line.toString());
		}

		return lines;
	}
}
