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

import java.util.List;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Adds "Mods" by splitting a vanilla button's row in half (the button is found by its
 * translation key): the vanilla button keeps the left half, "Mods" takes the right half.
 * Nothing else moves, so no button can end up over other text at large GUI scales.
 * Not done when the real Mod Menu is installed.
 * (Outside the Mixin package: classes there cannot be loaded as ordinary classes.)
 */
public final class MenuButtons {
	private static final int GAP = 4;

	private MenuButtons() { }

	/** @return the button to add, or null */
	public static Button modsButton(Screen screen, List<? extends GuiEventListener> children, String anchorKey) {
		if (ConfigScreens.realModMenuInstalled()) return null;

		AbstractWidget anchor = find(children, anchorKey);
		if (anchor == null) return null;

		int full = anchor.getWidth();
		int left = (full - GAP) / 2;
		anchor.setWidth(left);
		return Button.builder(Component.literal("Mods"), b -> ScreenNav.open(new FiberModsScreen(screen)))
				.bounds(anchor.getX() + left + GAP, anchor.getY(), full - left - GAP, 20).build();
	}

	private static AbstractWidget find(List<? extends GuiEventListener> children, String key) {
		for (GuiEventListener child : children) {
			if (child instanceof AbstractWidget) {
				AbstractWidget w = (AbstractWidget) child;

				if (w.getMessage().getContents() instanceof TranslatableContents
						&& ((TranslatableContents) w.getMessage().getContents()).getKey().equals(key)) {
					return w;
				}
			}
		}

		return null;
	}
}
