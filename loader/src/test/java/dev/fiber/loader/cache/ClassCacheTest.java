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

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

public class ClassCacheTest {
	private static byte[] classBytes(Class<?> c) throws IOException {
		try (InputStream in = c.getResourceAsStream(c.getSimpleName() + ".class")) {
			return ClassCacheTestSupport.readAll(in);
		}
	}

	@Test
	public void savedClassesAreReusedWithSameFingerprint(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("class-cache.bin");
		byte[] bytes = classBytes(ClassCacheTest.class);
		ClassCache first = new ClassCache(file, "fp-1");
		Assertions.assertNull(first.get("a.B"));
		first.put("a.B", bytes, ref -> true);
		first.save();

		ClassCache second = new ClassCache(file, "fp-1");
		Assertions.assertArrayEquals(bytes, second.get("a.B"));
		Assertions.assertEquals(1, second.hits());
		Assertions.assertEquals("fp-1", ClassCache.readFingerprint(file));
	}

	@Test
	public void differentFingerprintStartsEmpty(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("class-cache.bin");
		ClassCache first = new ClassCache(file, "fp-1");
		first.put("a.B", classBytes(ClassCacheTest.class), ref -> true);
		first.save();

		Assertions.assertNull(new ClassCache(file, "fp-2").get("a.B"), "a changed mod set must not reuse old classes");
	}

	@Test
	public void damagedFileIsIgnored(@TempDir Path dir) throws IOException {
		Path file = dir.resolve("class-cache.bin");
		ClassCache first = new ClassCache(file, "fp-1");
		first.put("a.B", classBytes(ClassCacheTest.class), ref -> true);
		first.save();
		byte[] all = Files.readAllBytes(file);
		Files.write(file, java.util.Arrays.copyOf(all, all.length / 2));

		ClassCache second = new ClassCache(file, "fp-1");
		Assertions.assertNull(second.get("a.B"));
		Files.write(file, new byte[] {1, 2, 3});
		Assertions.assertNull(new ClassCache(file, "fp-1").get("a.B"));
	}

	@Test
	public void classesReferringToGeneratedClassesAreNotCached(@TempDir Path dir) throws IOException {
		ClassCache cache = new ClassCache(dir.resolve("class-cache.bin"), "fp");
		byte[] bytes = classBytes(ClassCacheTest.class);
		cache.put("x.Y", bytes, ref -> !ref.equals("org/junit/jupiter/api/Assertions"));
		Assertions.assertNull(cache.get("x.Y"));
		Assertions.assertEquals(1, cache.skipped());
	}

	@Test
	public void constantPoolReferencesAreFound() throws IOException {
		List<String> refs = ClassReferences.of(classBytes(ClassCacheTest.class));
		Assertions.assertTrue(refs.contains("dev/fiber/loader/cache/ClassCacheTest"));
		Assertions.assertTrue(refs.contains("org/junit/jupiter/api/Assertions"));
		Assertions.assertTrue(refs.contains("dev/fiber/loader/cache/ClassCache"));
	}

	@Test
	public void propertiesCommentsDoNotChangeTheFingerprint(@TempDir Path dir) throws IOException {
		Path a = dir.resolve("a.properties");
		Path b = dir.resolve("b.properties");
		Files.write(a, java.util.Arrays.asList("#Sun Nov 29 11:11:07 CET 2026", "shaders=true"), java.nio.charset.StandardCharsets.ISO_8859_1);
		Files.write(b, java.util.Arrays.asList("#Mon Nov 30 08:00:00 CET 2026", "shaders=true"), java.nio.charset.StandardCharsets.ISO_8859_1);
		Assertions.assertArrayEquals(Fingerprint.settingsOf(a), Fingerprint.settingsOf(b), "only the save date differs");

		Files.write(b, java.util.Arrays.asList("#Mon Nov 30 08:00:00 CET 2026", "shaders=false"), java.nio.charset.StandardCharsets.ISO_8859_1);
		Assertions.assertFalse(java.util.Arrays.equals(Fingerprint.settingsOf(a), Fingerprint.settingsOf(b)), "a changed value must count");

		Path json = dir.resolve("c.json");
		Files.write(json, "# not a comment in JSON".getBytes(java.nio.charset.StandardCharsets.UTF_8));
		Assertions.assertArrayEquals(Files.readAllBytes(json), Fingerprint.settingsOf(json));
	}
}
