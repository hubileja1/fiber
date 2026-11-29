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

import java.nio.charset.StandardCharsets;

/**
 * Text drawn from a pre-rendered atlas (Space Grotesk 700, see tools/gen_ui_assets.py).
 * Used where Minecraft's fonts are not loaded yet, such as the first loading screen.
 * Draws in physical pixels, at the atlas' native size.
 */
public final class BitmapFont {
	public final int size;
	public final int ascent;
	private final Tex atlas;
	private final int[][] glyphs = new int[128][]; // x, y, w, h, xoff, yoff
	private final float[] advance = new float[128];

	BitmapFont(Tex atlas, byte[] metrics) {
		this.atlas = atlas;
		int sz = 0;
		int asc = 0;

		for (String line : new String(metrics, StandardCharsets.US_ASCII).split("\n")) {
			if (line.isEmpty() || line.startsWith("#")) continue;
			String[] p = line.trim().split(" ");

			if (p[0].equals("meta")) {
				sz = Integer.parseInt(p[1]);
				asc = Integer.parseInt(p[2]);
				continue;
			}

			int c = Integer.parseInt(p[0]);
			if (c < 0 || c >= 128) continue;
			glyphs[c] = new int[] {Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3]), Integer.parseInt(p[4]),
					Integer.parseInt(p[5]), Integer.parseInt(p[6])};
			advance[c] = Float.parseFloat(p[7]);
		}

		this.size = sz;
		this.ascent = asc;
	}

	/** Width in pixels with extra {@code tracking} pixels between characters. */
	public int width(String s, float tracking) {
		float w = 0;

		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			w += (c < 128 && glyphs[c] != null ? advance[c] : advance['?']) + (i + 1 < s.length() ? tracking : 0);
		}

		return Math.round(w);
	}

	/** Draws with the top of the text at {@code top}. */
	public void draw(Gfx g, String s, int x, int top, float tracking, int argb) {
		float pen = x;
		int baseline = top + ascent;

		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			if (c >= 128 || glyphs[c] == null) c = '?';
			int[] gl = glyphs[c];

			if (c != ' ') {
				g.image(atlas, Math.round(pen) + gl[4], baseline + gl[5], gl[0], gl[1], gl[2], gl[3], argb);
			}

			pen += advance[c] + tracking;
		}
	}
}
