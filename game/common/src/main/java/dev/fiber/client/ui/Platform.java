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

import java.io.IOException;
import java.util.Locale;

/**
 * Opens links and folders with the operating system, the way vanilla's Util.OS did
 * (Minecraft 26.3 removed that API, so Fiber does it itself on every version).
 */
public final class Platform {
	private Platform() { }

	/** Opens an http(s) URL, or a file/folder path, in the system's default application. */
	public static void open(String target) {
		if (target == null || target.isEmpty()) return;
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		String[] cmd;

		if (os.contains("win")) {
			cmd = new String[] {"rundll32", "url.dll,FileProtocolHandler", target};
		} else if (os.contains("mac")) {
			cmd = new String[] {"open", target};
		} else {
			cmd = new String[] {"xdg-open", target};
		}

		try {
			new ProcessBuilder(cmd).start();
		} catch (IOException e) {
			System.err.println("Fiber: could not open " + target + ": " + e);
		}
	}

	/** Only http(s) links from mod metadata are opened. */
	public static boolean isWebLink(String s) {
		String l = s.toLowerCase(Locale.ROOT);
		return l.startsWith("https://") || l.startsWith("http://");
	}
}
