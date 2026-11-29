# Fiber

Fiber is a mod loader for Minecraft: Java Edition **1.21.4 and newer**
(including 26.x pre-releases). It runs existing Fabric mods unchanged: Fabric
API, Lithium and friends are installed into `mods/` as usual.

Fiber is a fork of Fabric Loader and Fabric Installer (Apache-2.0); see
[NOTICE](NOTICE).

Fiber's version number is the Fabric Loader version it is built from: Fiber
0.20.1 contains Fabric Loader 0.20.1.

Downloads: [Releases](https://github.com/hubileja1/fiber/releases) ·
Bug reports: [Issues](https://github.com/hubileja1/fiber/issues)

## Install
Run `fiber-installer-<version>.exe`, pick a Minecraft version and your launcher,
and click **Install**. No separate Java is needed if the Minecraft Launcher or
Prism Launcher is installed. The installer works offline (it only contacts
Mojang to list versions); the launcher downloads Minecraft itself.

| Launcher | What the installer does |
|---|---|
| Minecraft Launcher (standalone or Microsoft Store) | adds the **Fiber &lt;version&gt;** profile with the Fiber icon |
| Prism Launcher, MultiMC | creates the **Fiber &lt;version&gt;** instance with the Fiber icon |
| Launchers that read `.minecraft/versions` (e.g. SKLauncher) | adds the `fiber-loader-…` version |
| Others that import Prism/MultiMC instances | saves an instance `.zip` to import |

Modrinth App, CurseForge App and closed clients (Lunar, Feather, Badlion) only
offer loaders from their own lists and cannot be supported by an installer.

On other systems run the jar: `java -jar fiber-installer-<version>.jar`
(`java -jar fiber-installer-<version>.jar help` lists command-line options).

## In the game
- **Loading screen** in Fiber's colours with "Loading mods X / Y".
- **Mods** button on the title screen and in the pause menu: search, descriptions,
  icons, authors, links, how long each mod took to start, and the mod's config screen
  for mods that support Mod Menu. Installing Mod Menu replaces Fiber's list.
- **Crash reports** start with the mod or Mixin that most likely caused the crash.
- **Warnings** before the game starts when installed mods conflict.

These run on Minecraft 1.21.4 - 1.21.11, 26.1 - 26.3 and (experimental) 26.4. On other
versions Fiber still loads mods, without its own screens.

## Build
Requires JDK 21+ (JDK 25 to run 26.x).
```
cd game && ./gradlew collectVariants  # in-game UI, one build per Minecraft API generation
cd loader && ./gradlew build
cd installer && ./gradlew build     # -> installer/build/libs/fiber-installer-<version>.exe (built on Windows)
```

## Startup performance
Measurements will be added together with the loader optimisations.
