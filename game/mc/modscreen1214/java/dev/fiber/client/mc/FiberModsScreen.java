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

import dev.fiber.client.ui.ModList;
import net.minecraft.client.gui.GuiGraphics;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Fiber's mod list screen (1.21.4 - 1.21.8). All logic is in {@link ModList}. */
public class FiberModsScreen extends Screen implements ModList.Host {
	private final Screen parent;
	private ModList list;

	public FiberModsScreen(Screen parent) {
		super(Component.literal("Mods"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		if (list == null) list = new ModList(this);
	}

	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		list.render(new GfxImpl(graphics), mouseX, mouseY);
	}

	@Override
	public boolean mouseClicked(double x, double y, int button) {
		return list.mouseClicked(x, y, button == InputConstants.MOUSE_BUTTON_LEFT);
	}

	@Override
	public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
		return list.mouseScrolled(x, y, vertical);
	}

	@Override
	public boolean keyPressed(int key, int scanCode, int modifiers) {
		return list.keyPressed(listKey(key)) || super.keyPressed(key, scanCode, modifiers);
	}

	@Override
	public boolean charTyped(char c, int modifiers) {
		return list.charTyped(c);
	}

	/** Key codes of this Minecraft version (26.3+ uses SDL codes) -> the list's key ids. */
	private static int listKey(int key) {
		return ModList.listKey(key, InputConstants.KEY_ESCAPE, InputConstants.KEY_RETURN, InputConstants.KEY_BACKSPACE,
				InputConstants.KEY_DOWN, InputConstants.KEY_UP, InputConstants.KEY_PAGEUP, InputConstants.KEY_PAGEDOWN);
	}

	@Override
	public void onClose() {
		ScreenNav.open(parent);
	}

	@Override
	public void close() {
		onClose();
	}

	@Override
	public boolean hasConfig(String modId) {
		return ConfigScreens.has(modId);
	}

	@Override
	public void openConfig(String modId) {
		Screen config = ConfigScreens.create(modId, this);
		if (config != null) ScreenNav.open(config);
	}
}
