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
 * Automation for tests/client-smoke (enabled with {@code -Dfiber.uiTest=1}; never active
 * otherwise): reports when the title screen is reached and quits the game a few seconds
 * later so the test run ends by itself.
 */
public final class UiTest {
	public static final boolean ENABLED = System.getProperty("fiber.uiTest") != null;
	private static boolean titleSeen;

	private UiTest() { }

	/** @param quit stops the game; may be called from any thread */
	public static synchronized void onTitleScreen(Runnable quit) {
		if (!ENABLED || titleSeen) return;
		titleSeen = true;
		System.out.println("[Fiber UI test] title screen");

		Thread t = new Thread(() -> {
			try {
				Thread.sleep(Long.getLong("fiber.uiTest.quitDelay", 8000L));
			} catch (InterruptedException e) {
				return;
			}

			System.out.println("[Fiber UI test] quitting");
			quit.run();
		}, "Fiber UI test");
		t.setDaemon(true);
		t.start();
	}
}
