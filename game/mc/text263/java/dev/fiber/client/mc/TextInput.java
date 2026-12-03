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

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * Text input for Fiber's screens (26.3+: the SDL window sends typed characters only while
 * text input is on, which vanilla switches with the focus of an EditBox).
 */
public final class TextInput {
	private TextInput() { }

	public static void focus(Screen screen, boolean focused) {
		Minecraft.getInstance().onTextInputFocusChange(screen, focused);

		if (dev.fiber.client.ui.UiTest.ENABLED) {
			Object enabled = "?";

			try {
				java.lang.reflect.Field f = com.mojang.blaze3d.platform.TextInputManager.class.getDeclaredField("textInputEnabled");
				f.setAccessible(true);
				enabled = f.get(Minecraft.getInstance().textInputManager());
			} catch (ReflectiveOperationException | RuntimeException e) {
				enabled = e.toString();
			}

			System.out.println("[Fiber UI test] text input " + (focused ? "requested" : "released") + ", enabled=" + enabled);
		}
	}
}
