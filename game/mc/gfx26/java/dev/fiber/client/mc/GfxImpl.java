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

package dev.fiber.client.mc;

import dev.fiber.client.ui.Gfx;
import dev.fiber.client.ui.Tex;
import dev.fiber.client.ui.UiAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.util.Util;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

/** {@link Gfx} on top of {@code GuiGraphicsExtractor}. */
public final class GfxImpl implements Gfx {
	private final GuiGraphicsExtractor g;

	public GfxImpl(GuiGraphicsExtractor g) {
		this.g = g;
		UiAssets.init(TexLoader.INSTANCE);
	}

	private static Font font() {
		return Minecraft.getInstance().font;
	}

	@Override
	public int width() {
		return Minecraft.getInstance().getWindow().getGuiScaledWidth();
	}

	@Override
	public int height() {
		return Minecraft.getInstance().getWindow().getGuiScaledHeight();
	}

	@Override
	public long millis() {
		return Util.getMillis();
	}

	@Override
	public double guiScale() {
		return Minecraft.getInstance().getWindow().getGuiScale();
	}

	@Override
	public void fill(int x0, int y0, int x1, int y1, int argb) {
		g.fill(x0, y0, x1, y1, argb);
	}

	@Override
	public void image(Tex tex, int x, int y, int u, int v, int w, int h, int argb) {
		g.blit(RenderPipelines.GUI_TEXTURED, (Identifier) tex.handle, x, y, u, v, w, h, tex.width, tex.height, argb);
	}

	@Override
	public void imageScaled(Tex tex, int x, int y, int w, int h, int argb) {
		g.blit(RenderPipelines.GUI_TEXTURED, (Identifier) tex.handle, x, y, 0, 0, w, h, tex.width, tex.height, tex.width, tex.height, argb);
	}

	@Override
	public void text(String s, int x, int y, int argb) {
		g.text(font(), s, x, y, argb, false);
	}

	@Override
	public int textWidth(String s) {
		return font().width(s);
	}

	@Override
	public int lineHeight() {
		return font().lineHeight;
	}

	@Override
	public void scissor(int x0, int y0, int x1, int y1) {
		g.enableScissor(x0, y0, x1, y1);
	}

	@Override
	public void noScissor() {
		g.disableScissor();
	}

	@Override
	public void pushPixelSpace() {
		float s = (float) (1.0 / guiScale());
		g.pose().pushMatrix();
		g.pose().scale(s, s);
	}

	@Override
	public void pop() {
		g.pose().popMatrix();
	}
}
