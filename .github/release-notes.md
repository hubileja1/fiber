Fiber is a mod loader for Minecraft: Java Edition **1.21.4 and newer** (including 26.x and pre-releases) that runs **Fabric mods unchanged**. Fiber @VERSION@ is built on Fabric Loader @VERSION@, so mods that require `fabricloader >= @VERSION@` work.

## Updated build (2026-12-05)

This build of Fiber @VERSION@ fixes:

- **Mod list on Minecraft 26.3 and 26.4:** clicks, typing in the search field and the keys Escape, Enter, Backspace, arrows and Page Up/Down did nothing, because Minecraft 26.3 renumbered mouse buttons and keys and only delivers typed text when a screen asks for it. The search field now takes text as soon as the list opens.
- No more startup warning for mods that recommend Mod Menu (such as LambDynamicLights and BetterF3): Fiber's built-in Mod Menu API covers them.

If you installed Fiber @VERSION@ before, run the new installer again.

## Download

| File | What it is |
|---|---|
| `fiber-installer-@VERSION@.exe` | Installer for Windows |
| `fiber-installer-@VERSION@.jar` | The same installer for macOS and Linux: `java -jar fiber-installer-@VERSION@.jar` |
| `fiber-loader-@VERSION@.jar` | The loader alone, for advanced setups |
| `SHA256SUMS.txt` | Checksums |

## Install

1. Run `fiber-installer-@VERSION@.exe`. No separate Java is needed if the Minecraft Launcher or Prism Launcher is installed.
2. Pick the Minecraft version and your launcher: Minecraft Launcher, Prism Launcher, MultiMC, another launcher that reads `.minecraft/versions`, or an instance `.zip` to import.
3. Click **Install** and start the **Fiber &lt;version&gt;** profile or instance. Put Fabric mods (and usually [Fabric API](https://modrinth.com/mod/fabric-api)) into the `mods` folder.

Windows may show "Windows protected your PC" because the installer is not code-signed yet. Choose **More info → Run anyway**.

## What Fiber adds

- **Loading screen** in Fiber's colours with "Loading mods X / Y".
- **Mods** button on the title screen and in the pause menu: search, descriptions, icons, links, the startup time of every mod, and config screens of mods that support Mod Menu. Installing Mod Menu replaces Fiber's list.
- **Crash reports** start with the mod or Mixin that most likely caused the crash.
- **Warnings** before the game starts when installed mods conflict or miss recommended mods.
- **Faster start**: transformed classes are cached between launches (about 5 % on servers and 8 % on clients in our measurements). Disable with `-Dfiber.classCache=false`.

The loading screen and mod list run on 1.21.4 – 1.21.11 and 26.1 – 26.3; 26.4 is experimental (tested on 26.4 Pre-Release 2). On other versions Fiber still loads mods, without its own screens.

## Known limitations

- The installer installs clients only.
- Automated tests did not yet cover opening a mod's config screen.
- In our tests Sodium 0.9.4-beta.2 on Minecraft 26.3 hung at startup, also with Fiber's screens disabled.

Fiber is a fork of Fabric Loader and Fabric Installer (Apache-2.0) and is not affiliated with FabricMC. See NOTICE for details.
