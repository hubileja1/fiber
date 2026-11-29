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

/** A texture registered with the game. {@code handle} is the version's texture id type. */
public final class Tex {
	public final Object handle;
	public final int width;
	public final int height;

	public Tex(Object handle, int width, int height) {
		this.handle = handle;
		this.width = width;
		this.height = height;
	}

	/** Loads textures; implemented per Minecraft version. */
	public interface Loader {
		/** Registers a PNG under {@code namespace:path} (replacing any texture there); null if it can't be loaded. */
		Tex loadAs(String namespace, String path, byte[] png);

		/** Registers a PNG under {@code fiber:<name>}. */
		default Tex load(String name, byte[] png) {
			return loadAs("fiber", name, png);
		}
	}
}
