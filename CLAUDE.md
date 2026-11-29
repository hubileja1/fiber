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
cd game && ./gradlew collectVariants         # fiber-ui (loading screen, mod list): 9 variants -> game/build/fiber-ui
python -I tools/check_mixins.py              # every Mixin target exists in every claimed MC version
cd loader && ./gradlew build                 # loader jar (nests game/build/fiber-ui/*.jar) + unit tests
cd installer && ./gradlew build              # installer jar + .exe (build/launch4j) + tests; needs the loader jar
cd installer && ./gradlew previewWindow      # render the window to build/preview/installer-window.png
python -I tools/build_intermediary.py        # regenerate the embedded intermediary bundle (rarely needed)
python -I tools/sync_upstream.py --check     # is there a newer Fabric Loader? (exit 3 = yes)
python -I tools/sync_upstream.py             # merge it on a branch, build, run all tests
python -I tools/gen_icons.py                 # regenerate icons after changing branding/
python -I tests/server-smoke/run_all.py      # headless servers: 1.21.4, 26.3 (+Fabric API, Lithium), 26.4-pre-2
python -I tests/server-smoke/smoke.py --mc <ver> --java <java> --mods fabric-api,lithium
python -I tests/client-smoke/client.py --mc 1.21.4 --java <java>   # real client, screenshots in tests/client-smoke/work
python -I tests/client-smoke/client.py --mc 1.21.4 --java <java> --world tests/server-smoke/work/1.21.4/world --jvm-arg=-Dfiber.uiTest.modListDelay=600000 --seconds 100   # in a world: pause menu shots
python -I tools/api_probe.py [class ...]     # diff Minecraft API members across versions (Loom jars)
python -I tools/bench_startup.py --mc 1.21.4 --java <java> --runs 5 --compare=-Dfiber.classCache=false   # A/B startup benchmark
```
- Each subproject (`loader/`, `installer/`) keeps its own upstream Gradle
  wrapper; there is no root build.
- JDK 25 (needed for 26.x) lives in `.tools/jdk-25*` (git-ignored).
- The user's global ~/.gradle/gradle.properties points Gradle at JDK 25, so both
  subprojects use Gradle 9.1 (8.x cannot run on Java 25).
- Smoke tests download from Mojang, maven.fabricmc.net and Modrinth; cache and
  server dirs are in `tests/server-smoke/{cache,work}` (git-ignored). They
  accept the Minecraft EULA for the throw-away server.
- Upstream unit tests and Fiber tests share one JVM: `FabricLauncherBase`
  allows a single `setLauncher`, reset it via reflection in Fiber tests.

## Versioning
- Fiber's version IS the upstream Fabric Loader version (`Fiber.VERSION =
  FabricLoaderImpl.VERSION`, read by both Gradle builds). Local builds get
  `+local`; set `FIBER_RELEASE=1` for release artifacts.
- Follow upstream with `tools/sync_upstream.py` (git subtree pull of `loader/`);
  `.github/workflows/upstream-sync.yml` runs it daily and opens a PR.

## Identity (stage 1)
- `dev.fiber.loader.Fiber`: name, version, builtin `fiber` mod.
- `fabricloader` mod = loader's `fabric.mod.json`, name "Fiber Loader". Jar = `fiber-loader-<version>.jar`.
- `FiberProperties`: `fiber.*` system properties alias `fabric.*`.
- Kept for compatibility: `Knot/Fabric` mixin service name, config file names
  (`fabric_loader_dependencies.json`, `fabric-server-launcher.properties`),
  `.fabric` cache dir, upstream icon file names (contents are Fiber art).
- Non-English `Messages_*.properties` are excluded from the jar.

## Installer (stage 2)
- Client only, no tabs. New code in `installer/src/main/java/dev/fiber/installer`;
  kept upstream helpers live in `net.fabricmc.installer.{util,launcher}`.
- Layout copies `branding/installer-reference.png`: each row centred on its own,
  controls at natural size, 463x324 window. Check with `./gradlew previewWindow`.
- Versions: Mojang manifest, everything released at/after 1.21.4 (by releaseTime).
  "Show snapshots" adds pre-releases, RCs and snapshots (all typed "snapshot"
  by Mojang, told apart by id). Offline fallback: versions installed in .minecraft.
- Offline install: loader jar + libraries (`build/embedded`, from the loader's
  `fabric-installer.json`) and intermediary for the 68 obfuscated versions
  (`src/main/resources/fiber/intermediary.tar.xz`, 284 MB of mappings -> 6.2 MB).
- Version json: `versions/fiber-loader-<fiber>-<mc>/`, inherits vanilla, libraries
  with `downloads.artifact.url = ""` (launcher must not download them).
- Profile: key `fiber-loader-<mc>`, name "Fiber <mc>", icon = data URI of
  branding/generated/icon-128.png, re-applied on every install.
- Targets (`InstallTarget`): official launcher (profile), Prism Launcher and
  MultiMC (`MultiMcInstance`: OneSix instance, component uid
  `net.fabricmc.fabric-loader` named "Fiber Loader" so they treat it as a Fabric
  instance, all jars local via `"MMC-hint": "local"`, icon key `fiber`), any
  `.minecraft/versions` launcher (folder), importable instance `.zip`.
  Prism format checked against Prism's source (Library.cpp, OneSixVersionFormat.cpp,
  Component.cpp KNOWN_MODLOADERS).
- .exe (`build/libs/fiber-installer-<v>.exe`) = `src/bootstrap/Bootstrap.cs`
  (compiled with .NET Framework 4 csc.exe, Fiber icon, asInvoker manifest) + the
  shadow jar appended; runs `javaw -jar <exe>`. Java search: JAVA_HOME, registry,
  PATH, Minecraft Launcher runtimes (any java-runtime-*), Prism's Java, common
  folders. Debug: FIBER_BOOTSTRAP_LOG=1, FIBER_BOOTSTRAP_SOURCES=minecraft,...
  Launch4j was dropped: its 260-char JRE path limit fits only one launcher runtime.

## Diagnostics (stage 3)
- `dev.fiber.loader.diagnostics.StartupProfiler`: per-mod time = entrypoints
  (timed in `FabricLoaderImpl.invokeEntrypoints`) + Mixin application
  (`MixinTimingExtension`, a Mixin `IExtension` registered in `Knot.init`, split
  by the `FabricUtil.KEY_MOD_ID` decoration of each applied mixin's config) +
  loader phases. Summary logged after the `client`/`server` stage ("Fiber startup
  profile"). Public read API for the mod list: `dev.fiber.loader.api.StartupTimes`.
- `ModWarnings`: soft problems (`conflicts`, unmet `recommends`) after resolution.
  Always logged; on the client a dialog (Continue / Continue, don't warn again /
  Quit); ignored keys in `config/fiber/ignored-warnings.txt`. Hard problems stay
  with upstream's error window.
- Crash analysis: `CrashAnalyzer` scores mods from Mixin config names in messages,
  Mixin handler names (`kind$id$modid$method`), `@MixinMerged`, and class ownership;
  never blames minecraft/java/fabricloader/fiber; Fabric API modules x0.3.
  `CrashReportAnnotator` (JVM shutdown hook) inserts it below the header of every
  crash report written during the run - works on all versions without patching
  Minecraft. `FabricGuiEntry.displayError` shows the culprit line for loader errors.
- `tests/server-smoke/smoke.py --crash-test` builds `fibercrashtest` (crashmod.py,
  Mixin into MinecraftServer.tickServer; 1.21.4 uses intermediary `method_3748`) and
  checks the real crash report. run_all.py includes it for 1.21.4 and 26.3.

## In-game UI: fiber-ui (stage 4)
- `game/`: Loom 1.19 multi-project; `settings.gradle` lists the variants: build MC
  version, extra `check` versions (compiled too), `minecraft` range, source layers.
  Shared code without Minecraft classes: `game/common` (draws through `Gfx`, loads
  images through `Tex.Loader`). Per-API-generation layers: `game/mc/<layer>`.
- 1.21.x variants use `fabric-loom-remap` + Mojang mappings (Loom remaps Mixin
  annotations itself, no refmap); 26.x use `fabric-loom` (no mappings).
- API breaks found with tools/api_probe.py: 1.21.5 DynamicTexture ctor, 1.21.6
  RenderPipeline/pose, 1.21.9 input events, 1.21.11 Identifier + net.minecraft.util.Util,
  26.1 GuiGraphicsExtractor/extractRenderState, 26.2 screens moved to Gui.setScreen,
  26.3 renderpearl package, 26.4 TextureProvider + GuiPipeline + no-arg extractRenderState.
- Ranges list only checked versions (26.3 also its patches; 26.4 = experimental, from
  pre-2, excluding snapshots). Elsewhere the loader skips fiber-ui; mods still load.
- Loading screen: drawn over vanilla LoadingOverlay at TAIL (vanilla logic must keep
  running: it finishes the reload). Vanilla visuals neutralised: brand background
  redirected, progress bar cancelled, Mojang logo texture replaced by a transparent one.
  Fade uses the game clock (`Util.getMillis`, GLFW based) - never System.nanoTime.
  Text comes from Space Grotesk bitmap atlases (fonts aren't loaded yet), images are
  drawn 1:1 in pixel space (`tools/gen_ui_assets.py`).
- `-Dfiber.uiTest=1` (tests only): logs overlay state, quits after the title screen.
- Mod list (stage 4b): `ModList`/`ModInfo` in common (search, details, icons from mod
  jars, links, profiler times via reflective StartupTimes, own buttons in Fiber colours);
  `FiberModsScreen` per render/input generation (`mc/modscreen*`). "Mods" button: title
  screen splits the "menu.online" (Realms) row, pause screen the "menu.returnToGame" row
  (`MenuButtons`, nothing is moved). Links/folders open via `Platform` (OS commands;
  26.3 removed Util.OS.openUri). Never put helpers in the Mixin package.
- Mod Menu API: `game/modmenu-api` (5 types, same signatures as Mod Menu) built twice
  (`modmenu-api-121` remapped, `modmenu-api-26`) as mod `fiber-modmenu-api` 0.0.1 that
  provides `modmenu`, nested in each variant. The real Mod Menu always wins (it is a root
  mod); `ConfigScreens.realModMenuInstalled()` then hides Fiber's button.
- Loader: `FiberUiVariants.prune` drops fiber-ui variants for other MC versions before
  resolution, so they never show up in "incompatible mods" explanations.
- Loader shows "Minecraft <ver>/Fiber" in the title corner (versionType launch argument
  in MinecraftGameProvider); the network brand stays "fabric" for server compatibility.
- Client test: `--mods`, `--jvm-arg`; with -Dfiber.uiTest=1 the game opens the mod list
  5 s after the title screen and quits 6 s later. Known: Sodium 0.9.4-beta.2 on 26.3
  hangs at startup in this test setup also without fiber-ui (not a Fiber issue).

## Optimisations (stage 5)
- `StartupProfiler` phase "Class transformation" (`TransformTimer`, outermost
  `KnotClassDelegate.getPostMixinClassByteArray` only) shows where startup goes.
- `dev.fiber.loader.cache`: `ClassCache` (gzip file, `.fiber/class-cache.bin`),
  `Fingerprint` (Fiber/Java/env, game + mod jars by path/size/mtime, config contents with
  .properties comments ignored, fabric./fiber./mixin. props; null = folder mods = no cache),
  `TransformCache` (init in Knot after initializeTransformers; save after startup and at
  exit; background preload). Hook in `KnotClassDelegate.getPostMixinClassByteArray0`:
  cache hit returns early; stores only results Mixin changed, and never classes that refer
  to classes missing as class files (MixinExtras LocalRefImpl etc., `ClassReferences`).
- Safety net: `class-cache.launch` marker while a cached launch runs; a crash report or a
  launch that did not end normally adds the fingerprint to `class-cache.disabled`.
- Benchmarks must be interleaved A/B (`--compare`); sequential runs drift by up to ~1 s.
- smoke.py/client.py `--keep` reuse the game dir (needed to exercise the cache).

## Releases
- `git tag -a v<fabric version> && git push origin v<version>` runs `.github/workflows/release.yml`
  (Windows: game variants, check_mixins, loader + installer with tests, SHA256SUMS, notes
  from `.github/release-notes.md`). The tag must equal FabricLoaderImpl.VERSION.
- Upstream .gitignore files in loader/ and installer/ are whitelists: new top-level files
  there must be added to them (HEADER_FIBER was silently missing once). Verify releases with
  a fresh clone build before tagging.
- v0.20.1 published 2026-11-29.

## Website
- `site/` (static HTML/CSS, Space Grotesk self-hosted) is deployed to GitHub Pages by
  `.github/workflows/pages.yml` on every change: https://hubileja1.github.io/fiber/
- Download buttons resolve the newest release through the GitHub API at page load and fall
  back to /releases/latest. Screenshots come from tests/client-smoke runs.
- Local preview: `.claude/launch.json` "site" (python http.server on 8765).
- SEO: title/brand "Fiber Loader", `site/sitemap.xml`, JSON-LD SoftwareApplication in index.html
  (`softwareVersion` and sitemap `lastmod` are static: update them on each release).
- `site/google5ec968ad229d816c.html` = Google Search Console ownership proof: never delete it.
