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

package dev.fiber.loader.crash;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class CrashAnalyzerTest {
	/** Mods: sodium (me.jellysquid...), coolmod (com.example.cool...), fabric-lifecycle-events-v1 (net.fabricmc.fabric...). */
	private static final class FakeIndex implements CrashAnalyzer.ModIndex {
		final Map<String, String> mixins = new HashMap<>();

		@Override
		public String modForClass(String className) {
			if (className.startsWith("me.jellysquid.mods.sodium.")) return "sodium";
			if (className.startsWith("com.example.cool.")) return "coolmod";
			if (className.startsWith("net.fabricmc.fabric.")) return "fabric-lifecycle-events-v1";
			if (className.startsWith("net.minecraft.")) return "minecraft";
			return null;
		}

		@Override
		public String modForMixinConfig(String configFile) {
			return configFile.equals("sodium.mixins.json") ? "sodium" : null;
		}

		@Override
		public String mixinForMethod(String className, String method) {
			return mixins.get(className + "#" + method);
		}

		@Override
		public CrashAnalyzer.ModInfo info(String modId) {
			switch (modId) {
			case "sodium": return new CrashAnalyzer.ModInfo("sodium", "Sodium", "0.6.13", "https://github.com/CaffeineMC/sodium/issues");
			case "coolmod": return new CrashAnalyzer.ModInfo("coolmod", "Cool Mod", "2.0", null);
			case "fabric-lifecycle-events-v1": return new CrashAnalyzer.ModInfo(modId, "Fabric Lifecycle Events (v1)", "2.5.4", null);
			case "minecraft": return new CrashAnalyzer.ModInfo("minecraft", "Minecraft", "26.3", null);
			default: return null;
			}
		}
	}

	private static StackTraceElement frame(String cls, String method) {
		return new StackTraceElement(cls, method, "X.java", 1);
	}

	private static Throwable exception(String message, StackTraceElement... frames) {
		RuntimeException e = new RuntimeException(message);
		e.setStackTrace(frames);
		return e;
	}

	@Test
	public void mixinHandlerNameBlamesItsMod() {
		Throwable t = exception("boom",
				frame("net.minecraft.client.renderer.LevelRenderer", "handler$zcd000$sodium$onRenderLevel"),
				frame("net.minecraft.client.renderer.LevelRenderer", "renderLevel"),
				frame("net.minecraft.client.Minecraft", "run"));

		List<CrashAnalyzer.Suspect> s = CrashAnalyzer.analyze(t, new FakeIndex());
		Assertions.assertEquals("sodium", s.get(0).mod.id);
		String report = CrashAnalyzer.format(s);
		Assertions.assertTrue(report.contains("Likely cause: Sodium (sodium) 0.6.13"), report);
		Assertions.assertTrue(report.contains("handler$zcd000$sodium$onRenderLevel runs inside net.minecraft.client.renderer.LevelRenderer"), report);
		Assertions.assertTrue(report.contains("Report the crash to: https://github.com/CaffeineMC/sodium/issues"), report);
		Assertions.assertFalse(report.contains("minecraft)"), "Minecraft itself is never blamed");
	}

	@Test
	public void mixinMergedAnnotationBlamesTheMixinsMod() {
		FakeIndex index = new FakeIndex();
		index.mixins.put("net.minecraft.world.level.Level#cool$tickExtra", "com.example.cool.mixin.LevelMixin");

		Throwable t = exception("tick failed",
				frame("net.minecraft.world.level.Level", "cool$tickExtra"),
				frame("net.minecraft.world.level.Level", "tick"));

		List<CrashAnalyzer.Suspect> s = CrashAnalyzer.analyze(t, index);
		Assertions.assertEquals("coolmod", s.get(0).mod.id);
		Assertions.assertTrue(s.get(0).reasons.get(0).contains("com.example.cool.mixin.LevelMixin"), s.get(0).reasons.toString());
	}

	@Test
	public void failedMixinApplicationNamesConfig() {
		Throwable cause = exception("Mixin [sodium.mixins.json:features.render.WorldRendererMixin] from phase [DEFAULT] in config [sodium.mixins.json] FAILED during APPLY",
				frame("org.spongepowered.asm.mixin.transformer.MixinProcessor", "applyMixins"));
		RuntimeException wrapper = new RuntimeException("Mixin transformation of net.minecraft.client.renderer.LevelRenderer failed", cause);
		wrapper.setStackTrace(new StackTraceElement[] {frame("net.fabricmc.loader.impl.launch.knot.KnotClassDelegate", "loadClass")});

		List<CrashAnalyzer.Suspect> s = CrashAnalyzer.analyze(wrapper, new FakeIndex());
		Assertions.assertEquals("sodium", s.get(0).mod.id);
		Assertions.assertTrue(s.get(0).reasons.get(0).startsWith("the error names its Mixin config sodium.mixins.json"));
	}

	@Test
	public void eventDispatcherIsNotBlamedForTheListenersCrash() {
		Throwable t = exception("NPE in listener",
				frame("net.fabricmc.fabric.impl.event.lifecycle.ServerTickEvents", "lambda$static$0"),
				frame("com.example.cool.CoolMod", "onTick"),
				frame("net.fabricmc.fabric.impl.event.lifecycle.ServerTickEvents", "invoke"),
				frame("net.minecraft.server.MinecraftServer", "tickServer"));

		List<CrashAnalyzer.Suspect> s = CrashAnalyzer.analyze(t, new FakeIndex());
		Assertions.assertEquals("coolmod", s.get(0).mod.id);
	}

	@Test
	public void vanillaCrashBlamesNobody() {
		Throwable t = exception("vanilla bug",
				frame("net.minecraft.world.level.chunk.LevelChunk", "getBlockState"),
				frame("java.lang.Thread", "run"));

		List<CrashAnalyzer.Suspect> s = CrashAnalyzer.analyze(t, new FakeIndex());
		Assertions.assertTrue(CrashAnalyzer.format(s).contains("No mod could be identified as the cause."));
		Assertions.assertNull(CrashAnalyzer.summaryLine(s));
	}

	private static final String REPORT = "---- Minecraft Crash Report ----\n"
			+ "// Uh... Did I do that?\n"
			+ "\n"
			+ "Time: 2026-11-29 10:00:00\n"
			+ "Description: Ticking entity\n"
			+ "\n"
			+ "java.lang.IllegalStateException: Cool mod exploded\n"
			+ "\tat knot//com.example.cool.CoolMod.explode(CoolMod.java:42)\n"
			+ "\tat knot//net.minecraft.world.entity.Entity.handler$abc000$coolmod$tick(Entity.java)\n"
			+ "\tat knot//net.minecraft.world.entity.Entity.tick(Entity.java:500)\n"
			+ "Caused by: java.lang.NullPointerException\n"
			+ "\tat knot//com.example.cool.Util.get(Util.java:1)\n"
			+ "\n"
			+ "\n"
			+ "A detailed walkthrough of the error, its code path and all known details is as follows:\n"
			+ "---------------------------------------------------------------------------------------\n"
			+ "-- Head --\n"
			+ "Stacktrace:\n"
			+ "\tat knot//me.jellysquid.mods.sodium.Foo.bar(Foo.java:1)\n";

	@Test
	public void reportGetsAnalysisRightAfterHeader() {
		String out = CrashReportAnnotator.annotate(REPORT, new FakeIndex());
		Assertions.assertNotNull(out);
		Assertions.assertTrue(out.startsWith("---- Minecraft Crash Report ----\n// Uh... Did I do that?\n\n" + CrashAnalyzer.SECTION_HEADER + "\n"
				+ "Likely cause: Cool Mod (coolmod) 2.0\n"), out);
		Assertions.assertTrue(out.endsWith(REPORT.substring(REPORT.indexOf("\nTime:"))), "the original report follows unchanged");
		Assertions.assertFalse(out.substring(0, out.indexOf("Time:")).contains("sodium"), "frames from the detailed section are ignored");
		Assertions.assertNull(CrashReportAnnotator.annotate(out, new FakeIndex()), "annotating twice does nothing");
		Assertions.assertNull(CrashReportAnnotator.annotate("not a crash report", new FakeIndex()));
	}

	@Test
	public void windowsLineEndingsAreKept() {
		String out = CrashReportAnnotator.annotate(REPORT.replace("\n", "\r\n"), new FakeIndex());
		Assertions.assertFalse(out.replace("\r\n", "").contains("\n"), "no bare LF inserted");
	}
}
