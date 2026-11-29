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

import java.io.IOException;

import com.mojang.blaze3d.platform.NativeImage;
import dev.fiber.client.ui.Png;
import dev.fiber.client.ui.Tex;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** Registers PNGs from Fiber's jar as dynamic textures. */
public final class TexLoader implements Tex.Loader {
	public static final TexLoader INSTANCE = new TexLoader();

	@Override
	public Tex loadAs(String namespace, String name, byte[] png) {
		int[] size = Png.size(png);
		if (size == null) return null;

		try {
			NativeImage image = NativeImage.read(png);
			ResourceLocation id = ResourceLocation.fromNamespaceAndPath(namespace, name);
			Minecraft.getInstance().getTextureManager().register(id, new DynamicTexture(() -> namespace + ":" + name, image));
			return new Tex(id, size[0], size[1]);
		} catch (IOException e) {
			return null;
		}
	}
}
