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

/**
 * The small drawing surface Fiber's UI needs, implemented once per Minecraft API generation
 * (see the version-specific {@code GfxImpl} classes). Coordinates are GUI units unless
 * {@link #pushPixelSpace()} switched to physical pixels. Colors are ARGB.
 */
public interface Gfx {
	/** Screen size in GUI units. */
	int width();

	int height();

	/** The game's clock (Util.getMillis), which Minecraft bases on GLFW's timer, not System.nanoTime. */
	long millis();

	/** Physical pixels per GUI unit. */
	double guiScale();

	void fill(int x0, int y0, int x1, int y1, int argb);

	/** Draws a {@code w}x{@code h} region of {@code tex} starting at texel {@code (u, v)}, tinted with {@code argb}. */
	void image(Tex tex, int x, int y, int u, int v, int w, int h, int argb);

	/** Draws the whole texture scaled to {@code w}x{@code h}. */
	void imageScaled(Tex tex, int x, int y, int w, int h, int argb);

	/** Text with Minecraft's font (only available once resources are loaded). */
	void text(String s, int x, int y, int argb);

	int textWidth(String s);

	int lineHeight();

	void scissor(int x0, int y0, int x1, int y1);

	void noScissor();

	/** From now on coordinates are physical pixels (1:1 with textures). Pair with {@link #pop()}. */
	void pushPixelSpace();

	void pop();
}
