"""Builds 'fibercrashtest', a tiny mod whose Mixin crashes the server on its first tick.

Used by smoke.py --crash-test to check, end to end, that Fiber's crash analysis
names the right mod at the top of a real Minecraft crash report.

The Mixin targets MinecraftServer.tickServer(BooleanSupplier). Names come from each
version's own mappings (not guessed):
  26.x   unobfuscated, official name 'tickServer'
  1.21.4 intermediary 'method_3748' (Mojang server mappings 'tickServer' -> obf 'a',
         intermediary 1.21.4: MinecraftServer a(BooleanSupplier)V -> method_3748)
"""
import json
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path

MOD_ID = "fibercrashtest"
TICK_METHOD = {
    "1.21.4": "method_3748",
}
DEFAULT_TICK_METHOD = "tickServer"  # unobfuscated versions (26.x)

MIXIN_SOURCE = """\
package dev.fiber.test.crash.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.MinecraftServer", remap = false)
public abstract class CrashMixin {
	@Inject(method = "@METHOD@(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"), remap = false)
	private void crashOnTick(CallbackInfo ci) {
		throw new IllegalStateException("Fiber crash test: intentional crash from a mixin");
	}
}
"""


def build(mc_version: str, javac: Path, mixin_jar: Path, out_jar: Path) -> Path:
    method = TICK_METHOD.get(mc_version, DEFAULT_TICK_METHOD)
    if mc_version.startswith("1.") and mc_version not in TICK_METHOD:
        raise SystemExit(f"crash test: no intermediary name known for Minecraft {mc_version}")

    tmp = Path(tempfile.mkdtemp(prefix="fibercrashtest"))
    try:
        src = tmp / "src" / "dev" / "fiber" / "test" / "crash" / "mixin" / "CrashMixin.java"
        src.parent.mkdir(parents=True)
        src.write_text(MIXIN_SOURCE.replace("@METHOD@", method), encoding="utf-8")
        classes = tmp / "classes"
        subprocess.run([str(javac), "--release", "17", "-proc:none", "-cp", str(mixin_jar), "-d", str(classes), str(src)], check=True)

        mod_json = {
            "schemaVersion": 1, "id": MOD_ID, "version": "1.0.0", "name": "Fiber Crash Test",
            "environment": "*", "mixins": [f"{MOD_ID}.mixins.json"],
            "contact": {"issues": "https://example.invalid/fibercrashtest/issues"},
        }
        mixins_json = {
            "required": True, "minVersion": "0.8", "package": "dev.fiber.test.crash.mixin",
            "compatibilityLevel": "JAVA_17", "mixins": ["CrashMixin"], "injectors": {"defaultRequire": 1},
        }
        out_jar.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(out_jar, "w") as z:
            z.writestr("fabric.mod.json", json.dumps(mod_json, indent=2))
            z.writestr(f"{MOD_ID}.mixins.json", json.dumps(mixins_json, indent=2))
            for f in classes.rglob("*.class"):
                z.write(f, f.relative_to(classes).as_posix())
        return out_jar
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
