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
 * Opacity of the loading screen, following vanilla {@code LoadingOverlay}: fade in over
 * 500 ms on resource reloads, stay opaque for one second after loading finished, then fade
 * out over one second. Times must come from the game's clock ({@link Gfx#millis()}), the one
 * vanilla used for the timestamps.
 */
public final class OverlayFade {
	private OverlayFade() { }

	public static float alpha(boolean fadeIn, long fadeInStart, long fadeOutStart, long now) {
		if (fadeOutStart > -1L) {
			float out = (now - fadeOutStart) / 1000.0f;
			if (out >= 1.0f) return 1.0f - Math.min(1.0f, out - 1.0f);
		}

		if (fadeIn && fadeInStart > -1L) {
			return Math.max(0.15f, Math.min(1.0f, (now - fadeInStart) / 500.0f));
		}

		return 1.0f;
	}

	/** Entry point used by the version-specific loading overlay mixins. */
	public static void draw(Gfx g, float progress, boolean fadeIn, long fadeInStart, long fadeOutStart) {
		UiAssets.hideVanillaLogo();
		long now = g.millis();
		float alpha = alpha(fadeIn, fadeInStart, fadeOutStart, now);

		if (UiTest.ENABLED && now - lastTrace >= 500) { // test diagnostics only
			lastTrace = now;
			System.out.printf("[Fiber UI test] loading screen progress=%.2f alpha=%.2f fadeIn=%s scale=%.1f size=%dx%d%n",
					progress, alpha, fadeIn, g.guiScale(), g.width(), g.height());
		}

		LoadingScreen.render(g, progress, alpha, !fadeIn);
	}

	private static long lastTrace;
}
