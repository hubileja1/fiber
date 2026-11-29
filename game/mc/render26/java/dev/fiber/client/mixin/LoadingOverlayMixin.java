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

import dev.fiber.client.mc.GfxImpl;
import dev.fiber.client.ui.OverlayFade;
import dev.fiber.client.ui.Theme;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import java.util.function.IntSupplier;

import net.minecraft.client.gui.screens.LoadingOverlay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws Fiber's loading screen over the vanilla one (26.1 - 26.3: extractRenderState). */
@Mixin(LoadingOverlay.class)
public abstract class LoadingOverlayMixin {
	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void fiber$draw(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
		LoadingOverlayAccessor state = (LoadingOverlayAccessor) this;
		OverlayFade.draw(new GfxImpl(graphics), state.fiber$progress(), state.fiber$fadeIn(), state.fiber$fadeInStart(), state.fiber$fadeOutStart());
	}

	/** Vanilla's background (red or black) becomes Fiber's, so it can't show through while fading. */
	@Redirect(method = "extractRenderState", at = @At(value = "INVOKE", target = "Ljava/util/function/IntSupplier;getAsInt()I"))
	private int fiber$background(IntSupplier brandBackground) {
		return Theme.BACKGROUND & 0xFFFFFF;
	}

	/** Vanilla's progress bar is replaced by Fiber's. */
	@Inject(method = "extractProgressBar", at = @At("HEAD"), cancellable = true)
	private void fiber$hideVanillaBar(GuiGraphicsExtractor graphics, int x0, int y0, int x1, int y1, float alpha, CallbackInfo ci) {
		ci.cancel();
	}
}
