/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonObject;

public class ScanStoreTest {

	private static final String PROGRAM = "0b3c2f6a-1111-2222-3333-444455556666";

	private static Finding finding(String address) {
		JsonObject evidence = new JsonObject();
		evidence.addProperty("callee", "strcpy");
		return new Finding("OPX001", "high", "high", "main", "00401000", address,
			"strcpy copies a string with no length limit.", evidence);
	}

	private static ScanStore.Saved saved(String scanId, Finding... findings) {
		JsonObject rules = new JsonObject();
		rules.addProperty("OPX001", 1);
		return new ScanStore.Saved(scanId, PROGRAM, 7, "2026-12-14T00:00:00Z", rules,
			List.of(findings), new JsonObject());
	}

	@Test
	public void newestScanIsLoadedByDefault() throws Exception {
		ScanStore store = new ScanStore(Files.createTempDirectory("opcodex-scans"));
		store.save(saved("0001aaaa", finding("00401010")));
		store.save(saved("0002bbbb", finding("00401020"), finding("00401030")));
		ScanStore.Saved newest = store.load(PROGRAM, null).orElseThrow();
		assertEquals("0002bbbb", newest.scanId());
		assertEquals(2, newest.findings().size());
		assertEquals(finding("00401020"), newest.findings().get(0));
		assertEquals("0001aaaa", store.load(PROGRAM, "0001aaaa").orElseThrow().scanId());
		assertTrue(store.load(PROGRAM, "0009ffff").isEmpty());
	}

	@Test
	public void idsThatCouldLeaveTheFolderAreRefused() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-scans");
		ScanStore store = new ScanStore(dir);
		assertThrows(IllegalArgumentException.class, () -> store.load(PROGRAM, "../../etc"));
		assertThrows(IllegalArgumentException.class, () -> store.load("..", null));
	}

	@Test
	public void sarifMapsSeverityAndAddresses() throws Exception {
		RuleSet rules = RuleSet.builtIn();
		JsonObject log = Sarif.log(new Sarif.Artifact("a.exe", PROGRAM, "ab", "00400000"),
			rules.all(), List.of(finding("00401010")), "1.0.0");
		JsonObject result = log.getAsJsonArray("runs").get(0).getAsJsonObject()
				.getAsJsonArray("results").get(0).getAsJsonObject();
		assertEquals("error", result.get("level").getAsString());
		assertEquals(0, result.get("ruleIndex").getAsInt());
		assertEquals(0x401010L, result.getAsJsonArray("locations").get(0).getAsJsonObject()
				.getAsJsonObject("physicalLocation").getAsJsonObject("address")
				.get("absoluteAddress").getAsLong());
		assertEquals(0x401010L, Sarif.parseAddress("ram:00401010"));
		assertEquals("note", Sarif.level("low"));
	}
}
