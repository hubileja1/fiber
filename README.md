# Fiber

![Fiber in Minecraft 1.21.4: loading screen, Mods button on the title screen, mod list with startup times, Mods button in the pause menu](site/assets/fiber-demo.gif)

Fiber is a mod loader for Minecraft: Java Edition **1.21.4 and newer**
(including 26.x pre-releases). It runs existing Fabric mods unchanged: Fabric
API, Lithium and friends are installed into `mods/` as usual.

Fiber is a fork of Fabric Loader and Fabric Installer (Apache-2.0); see
[NOTICE](NOTICE).

Fiber's version number is the Fabric Loader version it is built from: Fiber
0.20.1 contains Fabric Loader 0.20.1.

Website: [hubileja1.github.io/fiber](https://hubileja1.github.io/fiber/) ·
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
Fiber only speeds up the loader itself. It does not change the game and does not repeat
what Sodium, Lithium, FerriteCore or ModernFix do (they run on Fiber unchanged).

**Transformed class cache.** Every launch, Mixin rewrites the game classes that mods change.
Fiber stores the result in `.fiber/class-cache.bin` and reuses it on the next launch, as long as
nothing that could change it has changed: Fiber and Java versions, the game jars, every mod
jar, the settings in `config/` (comment lines of `.properties` files are ignored, because
Java writes the save date there) and `fabric.*`/`fiber.*`/`mixin.*` system properties.
Classes that refer to classes generated at runtime (e.g. MixinExtras' `@Local` helpers) are
never cached. If a launch that used the cache crashes or does not finish, the cache is
switched off for that set of mods and the crash report says so. Disable it with
`-Dfiber.classCache=false`. The cache file is read in the background while Mixin starts.

**Parallel jar scanning** comes from Fabric Loader: mod jars and the jars nested in them are
scanned in parallel (ForkJoin). Fiber keeps it; with 53 mods discovery and resolution take
about 100 ms, too little for further parallel work to be measurable.

Measured on a headless server with the same world, runs of the two variants interleaved
(A, B, A, B ...) so both see the same system state, median of 4-5 runs after 2 warm-ups
each; for the client, the time to the title screen.
Windows 11, Intel Arc B580, 2026-11-29.

| Setup | Without cache | With cache | Difference |
|---|---:|---:|---:|
| Server 1.21.4, 53 mods (Fabric API, Lithium, FerriteCore, Krypton, C2ME, Chunky, spark, Servux) | 7961 ms | 7559 ms | **-402 ms (-5.0 %)** |
| Server 26.3, same mods | 8119 ms | 7751 ms | **-368 ms (-4.5 %)** |
| Client 1.21.4, Fabric API + Sodium + Iris + Lithium, to title screen | 9478 ms | 8724 ms | **-754 ms (-8.0 %)** |

Where the time goes (server 1.21.4, medians): class transformation 1918 -> 1618 ms, of which
applying Mixins 293 -> 128 ms; discovery + resolution 99 ms and Mixin setup 121 ms are
unchanged. Results vary by a few hundred ms between sessions (an earlier session measured
-656 ms on the same server setup), so only interleaved comparisons are reported.
