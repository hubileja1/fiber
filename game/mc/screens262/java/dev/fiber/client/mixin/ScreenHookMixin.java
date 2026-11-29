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

package dev.fiber.client.mixin;

import dev.fiber.client.mc.FiberModsScreen;
import dev.fiber.client.mc.ScreenNav;
import dev.fiber.client.ui.UiTest;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Screen changes (26.2+: screens are managed by Gui.setScreen). Test automation only so far. */
@Mixin(Gui.class)
public abstract class ScreenHookMixin {
	@Inject(method = "setScreen", at = @At("HEAD"))
	private void fiber$onSetScreen(Screen screen, CallbackInfo ci) {
		if (UiTest.ENABLED && screen instanceof TitleScreen) {
			UiTest.onTitleScreen(() -> ScreenNav.open(new FiberModsScreen(screen)), Minecraft.getInstance()::execute, () -> Minecraft.getInstance().stop());
		}
	}
}
