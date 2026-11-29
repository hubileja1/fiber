/*
 * Reimplementation of the Mod Menu API for compatibility (com.terraformersmc.modmenu.api).
 * Original: Mod Menu, Copyright (c) 2018-2026 TerraformersMC and contributors, MIT License,
 * https://github.com/TerraformersMC/ModMenu. Signatures match Mod Menu so existing mods
 * that implement ModMenuApi work with Fiber's built-in mod list. When the real Mod Menu
 * is installed, this copy is not loaded.
 */

package com.terraformersmc.modmenu.api;

import net.minecraft.network.chat.Component;

public interface UpdateInfo {
	boolean isUpdateAvailable();

	default Component getUpdateMessage() {
		return null;
	}

	String getDownloadLink();

	UpdateChannel getUpdateChannel();
}
