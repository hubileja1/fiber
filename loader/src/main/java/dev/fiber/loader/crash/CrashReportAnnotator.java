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

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Adds Fiber's crash analysis to Minecraft crash reports.
 *
 * <p>Minecraft writes the report to {@code crash-reports/} and then shuts down. A JVM shutdown
 * hook then reads every report written during this run, analyses its stack trace with the
 * mods still loaded, and inserts the result right below the report's header. Working on the
 * written file keeps this independent of Minecraft's (obfuscated or not) crash report classes,
 * so it works on every supported version.
 */
public final class CrashReportAnnotator {
	/** Text before the detailed section, which repeats frames already in the main trace. */
	private static final String DETAILS_MARKER = "A detailed walkthrough of the error";

	private static volatile boolean installed;

	private CrashReportAnnotator() { }

	public static void install(Path gameDir) {
		if (installed) return;
		installed = true;

		long startMillis = System.currentTimeMillis();
		Path dir = gameDir.resolve("crash-reports");
		Thread hook = new Thread(() -> annotateReports(dir, startMillis), "Fiber crash report analysis");
		Runtime.getRuntime().addShutdownHook(hook);
	}

	/** One-line culprit guess for a live exception (loader error window, log), or null. */
	public static String summaryFor(Throwable t) {
		if (t == null) return null;

		try {
			return CrashAnalyzer.summaryLine(CrashAnalyzer.analyze(t, new LoaderModIndex()));
		} catch (Throwable e) {
			return null;
		}
	}

	static void annotateReports(Path dir, long sinceMillis) {
		if (!Files.isDirectory(dir)) return;

		CrashAnalyzer.ModIndex index;

		try {
			index = new LoaderModIndex();
		} catch (Throwable t) {
			return; // loader not initialized: nothing to attribute
		}

		try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.txt")) {
			for (Path file : files) {
				try {
					if (Files.getLastModifiedTime(file).toMillis() + 2000 < sinceMillis) continue;
					annotate(file, index);
					dev.fiber.loader.cache.TransformCache.crashed();
				} catch (Throwable t) {
					System.err.println("Fiber: could not analyse " + file + ": " + t);
				}
			}
		} catch (IOException e) {
			System.err.println("Fiber: could not read " + dir + ": " + e);
		}
	}

	/** @return true if the file was changed */
	static boolean annotate(Path file, CrashAnalyzer.ModIndex index) throws IOException {
		String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
		String annotated = annotate(text, index);
		if (annotated == null) return false;

		Files.write(file, annotated.getBytes(StandardCharsets.UTF_8));
		String summary = CrashAnalyzer.summaryLine(CrashAnalyzer.analyzeText(stackPart(text), index));
		String line = "Fiber crash analysis added to " + file.getFileName() + (summary != null ? ". " + summary : "");

		// Logging may already be shut down at this point; stderr ends up in the launcher log.
		try {
			Log.error(LogCategory.GENERAL, "%s", line);
		} catch (Throwable t) {
			// ignore
		}

		System.err.println(line);
		return true;
	}

	/** Returns the report with the analysis inserted after its header, or null if not applicable. */
	static String annotate(String report, CrashAnalyzer.ModIndex index) {
		if (report.contains(CrashAnalyzer.SECTION_HEADER)) return null; // already done
		if (!report.startsWith("---- ")) return null; // not a Minecraft report

		List<CrashAnalyzer.Suspect> suspects = CrashAnalyzer.analyzeText(stackPart(report), index);
		String section = CrashAnalyzer.format(suspects);

		// Header line and the witty comment line ("// ...") stay first.
		String nl = report.contains("\r\n") ? "\r\n" : "\n";
		int pos = report.indexOf('\n') + 1;

		if (report.startsWith("//", pos)) {
			int next = report.indexOf('\n', pos);
			pos = next < 0 ? report.length() : next + 1;
		}

		if (dev.fiber.loader.cache.TransformCache.usedThisLaunch()) {
			section += "Fiber's class cache was in use. It has been switched off for this set of mods; if the crash\n"
					+ "does not happen again, it was probably caused by the cache: please report it to Fiber.\n";
		}

		return report.substring(0, pos) + nl + section.replace("\n", nl) + report.substring(pos);
	}

	private static String stackPart(String report) {
		int details = report.indexOf(DETAILS_MARKER);
		return details < 0 ? report : report.substring(0, details);
	}
}
