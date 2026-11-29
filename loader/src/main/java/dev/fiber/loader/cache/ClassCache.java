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

package dev.fiber.loader.cache;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import net.fabricmc.loader.impl.util.log.Log;
import net.fabricmc.loader.impl.util.log.LogCategory;

/**
 * Cache of transformed game classes (after Mixin and the other class transformers), reused
 * across launches while nothing that could change the result has changed.
 *
 * <p>The cache is tied to a {@link Fingerprint} of everything that influences transformation:
 * the loader, Java, the game jars, every mod jar, the contents of the config folder and the
 * relevant system properties. On any difference the old cache is discarded. Only classes whose
 * bytes were actually changed (and classes Mixin generates) are stored.
 *
 * <p>File: {@code <game dir>/.fiber/class-cache.bin} (gzip; header, fingerprint, entries).
 */
public final class ClassCache {
	private static final int FORMAT = 1;
	private static final String MAGIC = "FIBER-CLASS-CACHE";

	private final Path file;
	private final String fingerprint;
	private final Map<String, byte[]> stored = new ConcurrentHashMap<>();
	private final Map<String, byte[]> added = new ConcurrentHashMap<>();
	private volatile boolean loaded;
	private Runnable firstHit;
	private int hits;
	private int misses;

	public ClassCache(Path file, String fingerprint) {
		this.file = file;
		this.fingerprint = fingerprint;
	}

	/** Cached bytes for a class, or null. */
	public byte[] get(String className) {
		ensureLoaded();
		byte[] b = stored.get(className);

		if (b == null) b = added.get(className);

		synchronized (this) {
			if (b != null) {
				if (hits == 0 && firstHit != null) firstHit.run();
				hits++;
			} else {
				misses++;
			}
		}

		return b;
	}

	/**
	 * Remembers the transformed bytes of a class for the next launch, unless the class refers to
	 * a class that only exists because something generated it during this launch (for example
	 * MixinExtras' LocalRef implementations): on a cached launch that generator would not run,
	 * so such classes are always transformed normally.
	 *
	 * @param exists tells whether a class (internal name) exists as a class file
	 */
	public void put(String className, byte[] bytes, java.util.function.Predicate<String> exists) {
		if (bytes == null || stored.containsKey(className)) return;

		try {
			for (String ref : ClassReferences.of(bytes)) {
				if (ref.startsWith("java/") || ref.startsWith("javax/") || ref.startsWith("jdk/") || ref.startsWith("sun/")) continue;
				if (ref.equals(className.replace('.', '/'))) continue;
				String dotted = ref.replace('/', '.');
				if (stored.containsKey(dotted) || added.containsKey(dotted)) continue;

				if (!exists.test(ref)) {
					synchronized (this) {
						skipped++;
					}

					return;
				}
			}
		} catch (RuntimeException e) {
			return; // unreadable class file: don't cache it
		}

		added.put(className, bytes);
	}

	private int skipped;

	/** Classes not cached because they depend on classes generated at runtime. */
	public synchronized int skipped() {
		return skipped;
	}

	/** Called once, when the first cached class is used in this launch. */
	public synchronized void onFirstHit(Runnable action) {
		this.firstHit = action;
	}

	public Path file() {
		return file;
	}

	public String fingerprint() {
		return fingerprint;
	}

	/** Deletes the cache file and forgets the loaded entries. */
	public synchronized void discard() {
		stored.clear();
		added.clear();

		try {
			Files.deleteIfExists(file);
		} catch (IOException e) {
			// the fingerprint is disabled anyway
		}
	}

	public synchronized int hits() {
		return hits;
	}

	public synchronized int misses() {
		return misses;
	}

	public int size() {
		ensureLoaded();
		return stored.size() + added.size();
	}

	/** Starts reading the cache file in the background (it is needed once game classes load). */
	public void preload() {
		Thread t = new Thread(this::ensureLoaded, "Fiber class cache reader");
		t.setDaemon(true);
		t.start();
	}

	private void ensureLoaded() {
		if (loaded) return;

		synchronized (this) {
			if (loaded) return;
			read();
			loaded = true;
		}
	}

	private void read() {
		if (!Files.isRegularFile(file)) return;

		try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file)), 1 << 16))) {
			if (!MAGIC.equals(in.readUTF()) || in.readInt() != FORMAT) {
				Log.info(LogCategory.GENERAL, "Class cache has an unknown format, rebuilding it");
				return;
			}

			String cachedFingerprint = in.readUTF();

			if (!cachedFingerprint.equals(fingerprint)) {
				Log.info(LogCategory.GENERAL, "Mods, game or configuration changed: rebuilding the class cache");
				return;
			}

			int count = in.readInt();

			for (int i = 0; i < count; i++) {
				String name = in.readUTF();
				byte[] bytes = new byte[in.readInt()];
				in.readFully(bytes);
				stored.put(name, bytes);
			}

			Log.info(LogCategory.GENERAL, "Class cache: %d transformed classes reused", count);
		} catch (EOFException e) {
			stored.clear();
			Log.warn(LogCategory.GENERAL, "Class cache is truncated, rebuilding it");
		} catch (IOException | RuntimeException e) {
			stored.clear();
			Log.warn(LogCategory.GENERAL, "Class cache could not be read (%s), rebuilding it", e);
		}
	}

	/** Writes the cache if classes were added in this session. Safe to call more than once. */
	public synchronized void save() {
		if (added.isEmpty()) return;
		ensureLoaded();

		Path tmp = file.resolveSibling(file.getFileName() + ".tmp");

		try {
			Files.createDirectories(file.getParent());
			Map<String, byte[]> all = new ConcurrentHashMap<>(stored);
			all.putAll(added);

			try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp), 1 << 16)))) {
				out.writeUTF(MAGIC);
				out.writeInt(FORMAT);
				out.writeUTF(fingerprint);
				out.writeInt(all.size());

				for (Map.Entry<String, byte[]> e : all.entrySet()) {
					out.writeUTF(e.getKey());
					out.writeInt(e.getValue().length);
					out.write(e.getValue());
				}
			}

			try {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (AtomicMoveNotSupportedException e) {
				Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
			}

			stored.putAll(added);
			added.clear();
		} catch (IOException | RuntimeException e) {
			try {
				Files.deleteIfExists(tmp);
			} catch (IOException ignored) {
				// nothing else to do
			}

			Log.warn(LogCategory.GENERAL, "Class cache could not be written: %s", e);
		}
	}

	/** Reads a fingerprint-only header, for tests and diagnostics. */
	static String readFingerprint(Path file) throws IOException {
		try (InputStream raw = Files.newInputStream(file);
				DataInputStream in = new DataInputStream(new GZIPInputStream(raw))) {
			in.readUTF();
			in.readInt();
			return in.readUTF();
		}
	}

	static byte[] utf8(String s) {
		return s.getBytes(StandardCharsets.UTF_8);
	}
}
