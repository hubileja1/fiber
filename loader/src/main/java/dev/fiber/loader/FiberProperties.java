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

package dev.fiber.loader;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * System property aliases.
 *
 * <p>Every upstream {@code fabric.*} property keeps working unchanged. In addition,
 * {@code fiber.<name>} may be used as an alias for {@code fabric.<name>}. An explicitly
 * set {@code fabric.*} property always wins over its {@code fiber.*} alias.
 */
public final class FiberProperties {
	private static final String FIBER_PREFIX = "fiber.";
	private static final String FABRIC_PREFIX = "fabric.";

	private static volatile boolean applied;

	private FiberProperties() { }

	/** Copies {@code fiber.*} properties to their {@code fabric.*} names. Idempotent. */
	public static void applyAliases() {
		if (applied) return;
		applyAliases(System.getProperties());
		applied = true;
	}

	static void applyAliases(Properties props) {
		List<String> keys = new ArrayList<>(props.stringPropertyNames());

		for (String key : keys) {
			if (!key.startsWith(FIBER_PREFIX)) continue;

			String fabricKey = FABRIC_PREFIX + key.substring(FIBER_PREFIX.length());

			if (props.getProperty(fabricKey) == null) {
				props.setProperty(fabricKey, props.getProperty(key));
			}
		}
	}
}
