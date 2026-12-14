/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.report;

import java.util.*;

import com.google.gson.*;

import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.scan.Finding;

/**
 * Everything a report shows, already read from the program: the triage summary, the newest
 * scan's findings (if any) and recorded history. Every string here comes from the analysed
 * program or from people and agents, so renderers must escape all of it.
 */
public record ReportData(String programName, String programId, String sha256,
		JsonObject summary, ScanInfo scan, List<JournalEntry> history, String generatedAt) {

	/** The scan the findings come from. */
	public record ScanInfo(String scanId, String time, long revision, List<Finding> findings) {
	}

	/** Most rows shown in any one table, so reports of huge programs stay readable. */
	public static final int MAX_ROWS = 500;

	public ReportData {
		summary = summary == null ? new JsonObject() : summary.deepCopy();
		history = history == null ? List.of() : List.copyOf(history);
	}

	String text(String key) {
		JsonElement value = summary.get(key);
		return value == null || value.isJsonNull() ? "" : value.getAsString();
	}

	JsonArray array(String key) {
		JsonElement value = summary.get(key);
		return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
	}

	static String field(JsonElement object, String key) {
		if (object == null || !object.isJsonObject()) {
			return "";
		}
		JsonElement value = object.getAsJsonObject().get(key);
		return value == null || value.isJsonNull() ? "" : value.isJsonPrimitive()
				? value.getAsString()
				: value.toString();
	}

	/** Findings counted by severity, highest first. */
	Map<String, Long> counts() {
		Map<String, Long> out = new LinkedHashMap<>();
		for (String severity : List.of("high", "medium", "low")) {
			out.put(severity, scan == null ? 0
					: scan.findings().stream().filter(f -> f.severity().equals(severity)).count());
		}
		return out;
	}

	/** The program facts shown first, as label → value. */
	Map<String, String> facts() {
		Map<String, String> out = new LinkedHashMap<>();
		out.put("Format", text("format"));
		out.put("Language", text("language"));
		out.put("Compiler", text("compiler"));
		out.put("Address size", text("addressSize") + " bits, " + text("endian") + " endian");
		out.put("Image base", text("imageBase"));
		out.put("Functions", text("functionCount"));
		out.put("Defined strings", text("stringCount"));
		if (sha256 != null && !sha256.isBlank()) {
			out.put("SHA-256", sha256);
		}
		return out;
	}
}
