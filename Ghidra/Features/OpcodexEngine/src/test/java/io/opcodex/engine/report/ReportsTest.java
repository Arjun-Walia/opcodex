/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.report;

import static org.junit.Assert.*;

import java.util.List;

import org.junit.Test;

import com.google.gson.*;

import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.scan.Finding;

public class ReportsTest {

	private static final String SCRIPT = "<script>alert('x')</script>";
	private static final String ATTRIBUTE = "\"><img src=x onerror=alert(1)>";

	/** A program whose every string tries to break out of the report. */
	private static ReportData hostile() {
		JsonObject summary = new JsonObject();
		summary.addProperty("format", "Portable Executable (PE)");
		summary.addProperty("language", "x86:LE:64:default");
		summary.addProperty("functionCount", 3);
		JsonArray blocks = new JsonArray();
		JsonObject block = new JsonObject();
		block.addProperty("name", ".text" + SCRIPT);
		block.addProperty("start", "00401000");
		block.addProperty("end", "00401fff");
		block.addProperty("size", 4096);
		block.addProperty("permissions", "r-x");
		block.addProperty("entropy", 6.1);
		blocks.add(block);
		summary.add("blocks", blocks);
		JsonArray strings = new JsonArray();
		JsonObject s = new JsonObject();
		s.addProperty("address", "00402000");
		s.addProperty("kind", "url");
		s.addProperty("value", "https://evil.example/x | `rm -rf` [link](https://evil.example)\n# heading");
		strings.add(s);
		summary.add("notableStrings", strings);
		JsonObject evidence = new JsonObject();
		evidence.addProperty("callee", "strcpy");
		Finding finding = new Finding("OPX001", "high", "high", "main" + ATTRIBUTE, "00401000",
			"00401010", "strcpy copies " + SCRIPT, evidence);
		JournalEntry note = new JournalEntry("e1", "2026-12-14T00:00:00Z", "mcp:agent",
			"comment.set", "p1", 1, 2, new JsonObject(), JsonNull.INSTANCE, JsonNull.INSTANCE, null,
			"pre comment at 00401010: " + ATTRIBUTE);
		return new ReportData("evil" + SCRIPT + ".exe", "p1", "abc123", summary,
			new ReportData.ScanInfo("00aa", "2026-12-14T00:00:00Z", 2, List.of(finding)),
			List.of(note), "2026-12-14T01:00:00Z");
	}

	@Test
	public void htmlEscapesEveryProgramStringAndLoadsNothing() {
		String html = Reports.html(hostile());
		assertTrue(html.startsWith("<!DOCTYPE html>"));
		assertFalse(html.contains("<script"));
		assertFalse(html.contains("<img"));
		assertFalse(html.contains("onerror=alert(1)>"));
		assertTrue(html.contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;"));
		assertTrue(html.contains("&quot;&gt;&lt;img src=x"));
		assertFalse("no external resources", html.matches("(?s).*<[^>]*\\s(src|href)\\s*=.*"));
		assertFalse(html.contains("<link"));
		assertTrue(html.contains("Content-Security-Policy"));
		assertTrue(html.contains("default-src 'none'"));
		assertTrue(html.contains("strcpy copies"));
		assertTrue(html.contains("pre comment at 00401010"));
		assertTrue(html.contains("<strong>1</strong> high"));
	}

	@Test
	public void markdownKeepsTablesIntactAndNeutralisesMarkup() {
		String md = Reports.markdown(hostile());
		assertTrue(md.startsWith("# Opcodex report: evil&lt;script&gt;"));
		assertFalse(md.contains("<script"));
		assertFalse(md.contains("<img"));
		assertTrue(md.contains("## Findings"));
		assertTrue(md.contains("1 findings: 1 high, 0 medium, 0 low"));
		for (String line : md.split("\n")) {
			if (line.startsWith("| 00402000")) {
				assertEquals("a string can't add table columns", 4,
					line.replace("\\|", "").chars().filter(c -> c == '|').count());
				assertTrue(line.contains("\\[link\\]"));
				assertTrue(line.contains("\\`rm"));
			}
		}
		assertFalse("newlines in strings can't start headings", md.contains("\n# heading"));
		assertTrue(md.contains("## History"));
		assertTrue(md.contains("mcp:agent"));
	}

	@Test
	public void unscannedProgramsSaySo() {
		ReportData data = new ReportData("a.exe", "p1", null, new JsonObject(), null, List.of(),
			"now");
		assertTrue(Reports.markdown(data).contains("hasn't been scanned"));
		assertTrue(Reports.html(data).contains("hasn&#39;t been scanned"));
	}
}
