# Fiber — working notes

Fiber is a fork of Fabric Loader + Fabric Installer for Minecraft Java
1.21.4 → 26.x (including pre-releases). It must load unmodified Fabric mods.

## Hard rules
- **Compatibility first.** Never rename or break `net.fabricmc.loader.api.*`,
  `net.fabricmc.api.*`, `net.fabricmc.loader.impl.*` (mods and launchers reach
  into impl), `KnotClient`/`KnotServer`, `fabric.mod.json` handling,
  entrypoints, Mixin, or `fabric.*` system properties.
- The loader must expose mod id `fabricloader` (with the **upstream** version,
  so mod `depends` work) and additionally `fiber`.
- All user-visible text is **English**: UI, logs, errors, crash reports,
  README, code comments. No Fabric name or logo in Fiber's own UI.
- New Fiber code goes in `dev.fiber.*`. Changes to upstream files are kept
  minimal and marked with `// Fiber:` comments to ease upstream merges.
- Never guess Minecraft APIs: check the decompiled sources of the exact version.

## Layout
- `loader/` — fork of fabric-loader (git subtree, upstream 0.20.1).
- `installer/` — fork of fabric-installer (git subtree), client-only.
- `branding/` — source logo / identity assets.
- `NOTICE`, `LICENSE` — Apache-2.0 + provenance.

## Mappings
- 1.21.x is obfuscated: an intermediary jar on the classpath makes the
  runtime namespace `intermediary` (`MappingConfiguration`).
- 26.x is unobfuscated: no mappings jar, runtime namespace `official`
  (= Mojang names). The installer only attaches intermediary for 1.21.x.
- 1.21.x needs Java 21, 26.x needs Java 25.

## Build & test
```
cd loader && ./gradlew build      # loader jar + unit tests
```
Each subproject (`loader/`, `installer/`) keeps its own upstream Gradle
wrapper; there is no root build. Baseline: upstream loader 0.20.1 builds with
JDK 22 and passes 41 tests (~6.5 min first build).
