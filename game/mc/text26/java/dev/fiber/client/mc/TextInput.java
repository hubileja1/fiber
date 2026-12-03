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

import net.minecraft.client.gui.screens.Screen;

/** Text input for Fiber's screens (up to 26.2: GLFW delivers typed characters without asking). */
public final class TextInput {
	private TextInput() { }

	public static void focus(Screen screen, boolean focused) {
	}
}
