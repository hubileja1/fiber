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

import java.util.ArrayList;
import java.util.List;

/** Lists the classes a class file refers to (CONSTANT_Class entries of its constant pool). */
final class ClassReferences {
	private ClassReferences() { }

	/** Internal names (a/b/C) of referenced classes; array descriptors are reduced to their element class. */
	static List<String> of(byte[] b) {
		List<String> out = new ArrayList<>();
		int count = u2(b, 8);
		int[] utf8Offset = new int[count];
		int[] classNameIndex = new int[count];
		int pos = 10;

		for (int i = 1; i < count; i++) {
			int tag = b[pos] & 0xFF;

			switch (tag) {
			case 1: // Utf8
				utf8Offset[i] = pos + 3;
				pos += 3 + u2(b, pos + 1);
				break;
			case 7: // Class
				classNameIndex[i] = u2(b, pos + 1);
				pos += 3;
				break;
			case 8: case 16: case 19: case 20: // String, MethodType, Module, Package
				pos += 3;
				break;
			case 15: // MethodHandle
				pos += 4;
				break;
			case 3: case 4: case 9: case 10: case 11: case 12: case 17: case 18:
				pos += 5;
				break;
			case 5: case 6: // Long, Double take two slots
				pos += 9;
				i++;
				break;
			default:
				throw new IllegalArgumentException("Unknown constant pool tag " + tag);
			}
		}

		for (int i = 1; i < count; i++) {
			if (classNameIndex[i] == 0) continue;
			int off = utf8Offset[classNameIndex[i]];
			String name = new String(b, off, u2(b, off - 2), java.nio.charset.StandardCharsets.UTF_8);

			if (name.startsWith("[")) {
				int l = name.indexOf('L');
				if (l < 0) continue; // primitive array
				name = name.substring(l + 1, name.length() - 1);
			}

			out.add(name);
		}

		return out;
	}

	private static int u2(byte[] b, int off) {
		return (b[off] & 0xFF) << 8 | b[off + 1] & 0xFF;
	}
}
