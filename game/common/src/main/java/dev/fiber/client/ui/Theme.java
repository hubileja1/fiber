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

/** Fiber's brand colors (branding/ identity sheet). */
public final class Theme {
	public static final int BACKGROUND = 0xFF07070C;
	public static final int SURFACE = 0xFF11111B;
	public static final int SURFACE_HOVER = 0xFF1A1A28;
	public static final int BORDER = 0xFF2A2A3E;
	public static final int TRACK = 0xFF1C1C2A;
	public static final int CYAN = 0xFF22D3EE;
	public static final int VIOLET = 0xFFA78BFA;
	public static final int TEXT = 0xFFF5F5FA;
	public static final int TEXT_DIM = 0xFF9A9AB0;

	private Theme() { }

	/** Linear interpolation between two ARGB colors. */
	public static int lerp(int a, int b, float t) {
		t = Math.max(0, Math.min(1, t));
		int aa = a >>> 24, ar = a >> 16 & 0xFF, ag = a >> 8 & 0xFF, ab = a & 0xFF;
		int ba = b >>> 24, br = b >> 16 & 0xFF, bg = b >> 8 & 0xFF, bb = b & 0xFF;
		return Math.round(aa + (ba - aa) * t) << 24 | Math.round(ar + (br - ar) * t) << 16
				| Math.round(ag + (bg - ag) * t) << 8 | Math.round(ab + (bb - ab) * t);
	}

	/** {@code argb} with its alpha multiplied by {@code alpha}. */
	public static int fade(int argb, float alpha) {
		int a = Math.round((argb >>> 24) * Math.max(0, Math.min(1, alpha)));
		return a << 24 | argb & 0xFFFFFF;
	}
}
