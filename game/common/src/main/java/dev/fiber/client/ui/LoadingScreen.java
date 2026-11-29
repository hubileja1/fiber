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

import java.util.Locale;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;

/**
 * Fiber's loading screen: dark background, the Fiber logo, a progress bar in the fiber
 * gradient and "Loading mods X / Y".
 *
 * <p>It is drawn on top of Minecraft's own loading overlay, whose logic (progress, fade
 * out, finishing the reload) stays untouched. Progress is the resource reload progress
 * reported by Minecraft; X is that progress applied to the number of installed mods, since
 * Minecraft does not report progress per mod.
 */
public final class LoadingScreen {
	private static int modCount = -1;

	private LoadingScreen() { }

	/**
	 * @param progress 0..1 reload progress
	 * @param alpha    0..1 opacity (fade in / fade out of the vanilla overlay)
	 * @param initial  true for the first load at startup, false for later resource reloads
	 */
	public static void render(Gfx g, float progress, float alpha, boolean initial) {
		if (alpha <= 0) return;
		progress = Math.max(0, Math.min(1, progress));

		g.pushPixelSpace();

		try {
			int w = (int) Math.round(g.width() * g.guiScale());
			int h = (int) Math.round(g.height() * g.guiScale());
			g.fill(0, 0, w, h, Theme.fade(Theme.BACKGROUND, alpha));

			int logoSize = UiAssets.pick(UiAssets.LOGO_SIZES, Math.min(h * 0.24, w * 0.3));
			int barWidth = (int) Math.min(w * 0.44, logoSize * 3.4);
			int barHeight = Math.max(4, Math.round(logoSize * 0.06f));
			int gap = Math.round(logoSize * 0.28f);
			BitmapFont font = UiAssets.font(UiAssets.pick(UiAssets.FONT_SIZES, logoSize * 0.13 + 6));
			int textHeight = font != null ? font.size : 0;

			int total = logoSize + gap + barHeight + (font != null ? gap / 2 + textHeight : 0);
			int top = (h - total) / 2;
			int cx = w / 2;

			Tex logo = UiAssets.logo(logoSize);
			if (logo != null) g.image(logo, cx - logoSize / 2, top, 0, 0, logoSize, logoSize, Theme.fade(0xFFFFFFFF, alpha));

			int barX = cx - barWidth / 2;
			int barY = top + logoSize + gap;
			pill(g, barX, barY, barWidth, barHeight, -1, alpha);
			int filled = Math.round(barWidth * progress);
			if (filled > 0) pill(g, barX, barY, Math.max(filled, barHeight), barHeight, barWidth, alpha);

			if (font != null) {
				String text = initial ? label(progress) : String.format(Locale.ENGLISH, "Reloading resources %d%%", Math.round(progress * 100));
				float tracking = font.size * 0.04f;
				font.draw(g, text, cx - font.width(text, tracking) / 2, barY + barHeight + gap / 2, tracking, Theme.fade(0xFFFFFFFF, alpha));
			}
		} finally {
			g.pop();
		}
	}

	static String label(float progress) {
		int total = modCount();
		int done = progress >= 1 ? total : (int) Math.floor(progress * total);
		return "Loading mods " + done + " / " + total;
	}

	/**
	 * A rounded bar. {@code gradientWidth} > 0 colors it with the fiber gradient spread over
	 * that width; -1 draws the empty track.
	 */
	private static void pill(Gfx g, int x, int y, int width, int height, int gradientWidth, float alpha) {
		float r = height / 2f;

		for (int row = 0; row < height; row++) {
			float dy = row + 0.5f - r;
			int inset = (int) Math.ceil(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
			int x0 = x + inset;
			int x1 = x + width - inset;
			if (x1 <= x0) continue;

			if (gradientWidth < 0) {
				g.fill(x0, y + row, x1, y + row + 1, Theme.fade(Theme.TRACK, alpha));
				continue;
			}

			// Gradient in steps of a few pixels: cheap and visually smooth.
			int step = Math.max(2, gradientWidth / 96);

			for (int sx = x0; sx < x1; sx += step) {
				int ex = Math.min(x1, sx + step);
				int color = Theme.lerp(Theme.CYAN, Theme.VIOLET, (sx - x) / (float) gradientWidth);
				g.fill(sx, y + row, ex, y + row + 1, Theme.fade(color, alpha));
			}
		}
	}

	/** Installed mods, without Minecraft, Java, the loader and the mods nested inside other mods. */
	public static int modCount() {
		if (modCount >= 0) return modCount;

		int n = 0;

		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			String id = mod.getMetadata().getId();
			if (mod.getMetadata().getType().equals("builtin") || mod.getContainingMod().isPresent()) continue;
			if (id.equals("fabricloader") || id.equals("fiber") || id.startsWith("fiber-ui")) continue;
			n++;
		}

		modCount = n;
		return n;
	}
}
