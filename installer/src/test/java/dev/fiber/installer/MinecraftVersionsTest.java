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

import java.util.ArrayList;
import java.util.List;

import mjson.Json;
import org.junit.Assert;
import org.junit.Test;

public class MinecraftVersionsTest {
	/** A trimmed copy of the shape of Mojang's manifest (newest first). */
	private static Json manifest() {
		String[][] rows = {
				{"26.4-pre-2", "snapshot", "2026-11-24T12:00:00+00:00"},
				{"26.4-snapshot-10", "snapshot", "2026-11-10T12:00:00+00:00"},
				{"26.3", "release", "2026-09-01T12:00:00+00:00"},
				{"26.3-rc-1", "snapshot", "2026-08-25T12:00:00+00:00"},
				{"26w14a", "snapshot", "2026-04-01T12:00:00+00:00"},
				{"1.21.11", "release", "2025-12-09T12:00:00+00:00"},
				{"1.21.5-pre1", "snapshot", "2025-03-10T12:00:00+00:00"},
				{"1.21.4", "release", "2024-12-03T10:12:57+00:00"},
				{"1.21.4-rc3", "snapshot", "2024-12-02T12:00:00+00:00"},
				{"1.21.3", "release", "2024-10-23T12:00:00+00:00"},
				{"b1.7.3", "old_beta", "2011-07-07T12:00:00+00:00"},
		};
		Json versions = Json.array();

		for (String[] r : rows) {
			versions.add(Json.object().set("id", r[0]).set("type", r[1]).set("releaseTime", r[2]).set("url", "https://example.invalid/" + r[0] + ".json"));
		}

		return Json.object().set("versions", versions);
	}

	@Test
	public void rangeStartsAt1214AndIncludesEverythingNewer() {
		MinecraftVersions v = MinecraftVersions.fromManifest(manifest());
		List<String> ids = ids(v.all());

		Assert.assertEquals("1.21.4", ids.get(ids.size() - 1));
		Assert.assertFalse(ids.contains("1.21.3"));
		Assert.assertFalse("pre-release of an older version must be excluded", ids.contains("1.21.4-rc3"));
		Assert.assertFalse(ids.contains("b1.7.3"));
		Assert.assertEquals("26.4-pre-2", ids.get(0));
	}

	@Test
	public void releasesOnlyByDefault() {
		List<String> ids = ids(MinecraftVersions.fromManifest(manifest()).list(false));
		Assert.assertEquals(java.util.Arrays.asList("26.3", "1.21.11", "1.21.4"), ids);
	}

	@Test
	public void showSnapshotsAddsPreReleasesCandidatesAndSnapshots() {
		List<String> ids = ids(MinecraftVersions.fromManifest(manifest()).list(true));
		Assert.assertTrue(ids.contains("26.4-pre-2"));
		Assert.assertTrue(ids.contains("26.3-rc-1"));
		Assert.assertTrue(ids.contains("26.4-snapshot-10"));
		Assert.assertTrue(ids.contains("26w14a"));
		Assert.assertTrue(ids.contains("1.21.5-pre1"));
	}

	@Test
	public void kinds() {
		Assert.assertEquals(MinecraftVersions.Kind.RELEASE, MinecraftVersions.kindOf("26.3", "release"));
		Assert.assertEquals(MinecraftVersions.Kind.PRE_RELEASE, MinecraftVersions.kindOf("26.4-pre-2", "snapshot"));
		Assert.assertEquals(MinecraftVersions.Kind.PRE_RELEASE, MinecraftVersions.kindOf("1.21.5-pre1", "snapshot"));
		Assert.assertEquals(MinecraftVersions.Kind.RELEASE_CANDIDATE, MinecraftVersions.kindOf("26.3-rc-1", "snapshot"));
		Assert.assertEquals(MinecraftVersions.Kind.RELEASE_CANDIDATE, MinecraftVersions.kindOf("1.21.4-rc3", "snapshot"));
		Assert.assertEquals(MinecraftVersions.Kind.SNAPSHOT, MinecraftVersions.kindOf("26.4-snapshot-10", "snapshot"));
		Assert.assertEquals(MinecraftVersions.Kind.SNAPSHOT, MinecraftVersions.kindOf("26w14a", "snapshot"));
	}

	private static List<String> ids(List<MinecraftVersions.Version> versions) {
		List<String> ret = new ArrayList<>();

		for (MinecraftVersions.Version v : versions) ret.add(v.id);

		return ret;
	}
}
