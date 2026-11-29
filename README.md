# Fiber

Fiber is a mod loader for Minecraft: Java Edition **1.21.4 and newer**
(including 26.x pre-releases). It runs existing Fabric mods unchanged: Fabric
API, Lithium and friends are installed into `mods/` as usual.

Fiber is a fork of Fabric Loader and Fabric Installer (Apache-2.0); see
[NOTICE](NOTICE).

## Install
1. Run the Minecraft Launcher once.
2. Run `fiber-installer-<version>.exe`, pick a Minecraft version and click
   **Install**. The installer works offline (it only needs Mojang's servers to
   list versions); the launcher downloads Minecraft itself.
3. Start the **Fiber <version>** profile in the launcher.

## Build
Requires JDK 21+ (JDK 25 to run 26.x).
```
cd loader && ./gradlew build
cd installer && ./gradlew build     # -> installer/build/launch4j/fiber-installer-<version>.exe
```

## Startup performance
Measurements will be added together with the loader optimisations.
