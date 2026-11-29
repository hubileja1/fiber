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

package dev.fiber.installer;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import mjson.Json;
import org.tukaani.xz.XZInputStream;

import net.fabricmc.installer.util.Utils;

/**
 * Files shipped inside the installer, so that installing needs no network access
 * except to Mojang: the Fiber loader jar, its libraries and intermediary mappings
 * for obfuscated Minecraft versions.
 */
public final class EmbeddedFiles {
	private static final String ROOT = "fiber/";

	/** A library jar shipped inside the installer. */
	public static final class Library {
		public final String name;
		public final String path;
		public final String sha1;
		public final long size;

		Library(String name, String path, String sha1, long size) {
			this.name = name;
			this.path = path;
			this.sha1 = sha1;
			this.size = size;
		}
	}

	private final Json loaderJson;
	private final Json intermediaryIndex;

	private EmbeddedFiles(Json loaderJson, Json intermediaryIndex) {
		this.loaderJson = loaderJson;
		this.intermediaryIndex = intermediaryIndex;
	}

	public static EmbeddedFiles load() throws IOException {
		return new EmbeddedFiles(Json.read(readResourceString("loader.json")), Json.read(readResourceString("intermediary.json")));
	}

	/** Fiber's own version, shown as the "Loader Version". */
	public String loaderVersion() {
		return loaderJson.at("version").asString();
	}

	public String clientMainClass() {
		return loaderJson.at("mainClass").at("client").asString();
	}

	public List<Library> libraries() {
		List<Library> ret = new ArrayList<>();

		for (Json lib : loaderJson.at("libraries").asJsonList()) {
			ret.add(new Library(lib.at("name").asString(), lib.at("path").asString(), lib.at("sha1").asString(), lib.at("size").asLong()));
		}

		return Collections.unmodifiableList(ret);
	}

	/** True if {@code gameVersion} is obfuscated and therefore needs intermediary mappings. */
	public boolean hasIntermediary(String gameVersion) {
		return intermediaryIndex.has(gameVersion);
	}

	/**
	 * Copies an embedded library into a Maven-style library folder ({@code libraries/<group>/<name>/...}).
	 * An existing file with the expected checksum is left untouched.
	 */
	public void installLibrary(Library lib, Path librariesDir) throws IOException {
		copyLibrary(lib, librariesDir.resolve(lib.path));
	}

	/** Copies an embedded library to {@code dest}, verifying its checksum. */
	public void copyLibrary(Library lib, Path dest) throws IOException {
		if (Files.isRegularFile(dest) && lib.sha1.equalsIgnoreCase(Utils.sha1String(dest))) return;

		Files.createDirectories(dest.toAbsolutePath().getParent());
		Path tmp = dest.resolveSibling(dest.getFileName() + ".tmp");

		try (InputStream in = openResource("libraries/" + lib.path)) {
			Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
		}

		String actual = Utils.sha1String(tmp);

		if (!actual.equalsIgnoreCase(lib.sha1)) {
			Files.deleteIfExists(tmp);
			throw new IOException("The installer is damaged: checksum mismatch for " + lib.name + ". Please download it again.");
		}

		Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
	}

	/** File name of a library, as used by launchers with a flat library folder (Prism, MultiMC). */
	public static String fileName(String mavenPath) {
		return mavenPath.substring(mavenPath.lastIndexOf('/') + 1);
	}

	/** Maven-style library name of the intermediary mappings for an obfuscated version. */
	public static String intermediaryName(String gameVersion) {
		return "net.fabricmc:intermediary:" + gameVersion;
	}

	public static String mavenPath(String name) {
		String[] parts = name.split(":", 3);
		return parts[0].replace('.', '/') + "/" + parts[1] + "/" + parts[2] + "/" + parts[1] + "-" + parts[2] + ".jar";
	}

	/**
	 * Writes the intermediary mappings jar for {@code gameVersion} into the library folder.
	 * A jar that already holds identical mappings (e.g. from another installer) is reused.
	 *
	 * @return the jar's location
	 */
	public Path installIntermediary(String gameVersion, Path librariesDir) throws IOException {
		Path dest = librariesDir.resolve(mavenPath(intermediaryName(gameVersion)));
		writeIntermediary(gameVersion, dest);
		return dest;
	}

	/** Writes the intermediary mappings jar for {@code gameVersion} to {@code dest}. */
	public void writeIntermediary(String gameVersion, Path dest) throws IOException {
		if (!hasIntermediary(gameVersion)) throw new IllegalArgumentException("No embedded intermediary for " + gameVersion);

		String expectedSha1 = intermediaryIndex.at(gameVersion).asString();

		if (Files.isRegularFile(dest) && expectedSha1.equalsIgnoreCase(mappingsSha1(dest))) return;

		byte[] tiny = extractMappings(gameVersion);

		if (!expectedSha1.equalsIgnoreCase(Utils.bytesToHex(sha1(tiny)))) {
			throw new IOException("The installer is damaged: checksum mismatch for the " + gameVersion + " mappings. Please download it again.");
		}

		Files.createDirectories(dest.toAbsolutePath().getParent());
		Path tmp = dest.resolveSibling(dest.getFileName() + ".tmp");

		try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
			writeEntry(zip, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n".getBytes(StandardCharsets.UTF_8));
			writeEntry(zip, "mappings/mappings.tiny", tiny);
		}

		Files.move(tmp, dest, StandardCopyOption.REPLACE_EXISTING);
	}

	/** Reads one version's mappings out of the solid xz-compressed tar archive. */
	byte[] extractMappings(String gameVersion) throws IOException {
		String wanted = gameVersion + ".tiny";

		try (InputStream in = new XZInputStream(new BufferedInputStream(openResource("intermediary.tar.xz"), 1 << 16))) {
			byte[] header = new byte[512];

			while (readFully(in, header)) {
				if (header[0] == 0) break; // end-of-archive marker

				String name = new String(header, 0, 100, StandardCharsets.US_ASCII).trim().replace("\0", "");
				long size = Long.parseLong(new String(header, 124, 12, StandardCharsets.US_ASCII).trim().replace("\0", ""), 8);
				long padded = (size + 511) / 512 * 512;

				if (name.equals(wanted)) {
					byte[] data = new byte[(int) size];
					if (!readFully(in, data)) throw new IOException("Truncated mappings archive");
					return data;
				}

				skipFully(in, padded);
			}
		}

		throw new FileNotFoundException("No embedded mappings for " + gameVersion);
	}

	private static String mappingsSha1(Path jar) {
		try (ZipFile zip = new ZipFile(jar.toFile())) {
			ZipEntry entry = zip.getEntry("mappings/mappings.tiny");
			if (entry == null) return null;

			try (InputStream in = zip.getInputStream(entry)) {
				return Utils.bytesToHex(sha1(readAll(in)));
			}
		} catch (IOException e) {
			return null; // unreadable: overwrite it
		}
	}

	private static void writeEntry(ZipOutputStream zip, String name, byte[] data) throws IOException {
		ZipEntry entry = new ZipEntry(name);
		entry.setTime(0L); // reproducible output
		zip.putNextEntry(entry);
		zip.write(data);
		zip.closeEntry();
	}

	static InputStream openResource(String path) throws IOException {
		InputStream in = EmbeddedFiles.class.getClassLoader().getResourceAsStream(ROOT + path);
		if (in == null) throw new FileNotFoundException("The installer is damaged: missing " + ROOT + path);
		return in;
	}

	private static String readResourceString(String path) throws IOException {
		try (InputStream in = openResource(path)) {
			return new String(readAll(in), StandardCharsets.UTF_8);
		}
	}

	static byte[] readAll(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		copy(in, out);
		return out.toByteArray();
	}

	private static void copy(InputStream in, OutputStream out) throws IOException {
		byte[] buf = new byte[1 << 16];
		int n;

		while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
	}

	private static boolean readFully(InputStream in, byte[] buf) throws IOException {
		int off = 0;

		while (off < buf.length) {
			int n = in.read(buf, off, buf.length - off);
			if (n < 0) return false;
			off += n;
		}

		return true;
	}

	private static void skipFully(InputStream in, long n) throws IOException {
		byte[] buf = new byte[1 << 16];

		while (n > 0) {
			int r = in.read(buf, 0, (int) Math.min(buf.length, n));
			if (r < 0) throw new IOException("Truncated mappings archive");
			n -= r;
		}
	}

	static byte[] sha1(byte[] data) {
		try {
			return MessageDigest.getInstance("SHA-1").digest(data);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
