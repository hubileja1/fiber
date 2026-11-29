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

package dev.fiber.loader.diagnostics;

/**
 * Wall time spent producing game classes (reading, pre-Mixin transformers, Mixin, writing).
 * Only the outermost call per thread is counted: Mixin loads other classes while
 * transforming one, and those would otherwise be counted twice.
 */
public final class TransformTimer {
	public static final String PHASE = "Class transformation";
	private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

	private TransformTimer() { }

	public static long enter() {
		return DEPTH.get()[0]++ == 0 ? System.nanoTime() : -1L;
	}

	public static void exit(long start) {
		DEPTH.get()[0]--;
		if (start >= 0) StartupProfiler.recordPhase(PHASE, System.nanoTime() - start);
	}
}
