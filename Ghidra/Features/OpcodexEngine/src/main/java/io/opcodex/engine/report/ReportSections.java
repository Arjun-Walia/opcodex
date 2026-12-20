/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.report;

import java.util.*;

import com.google.gson.JsonElement;

import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.scan.Finding;

/** The report's content as plain sections and tables, shared by every output format. */
final class ReportSections {

	/** A titled part of the report: an optional paragraph and an optional table. */
	record Section(String title, String text, List<String> header, List<List<String>> rows,
			int omitted) {
	}

	private ReportSections() {
	}

	static List<Section> build(ReportData data) {
		List<Section> out = new ArrayList<>();
		out.add(program(data));
		out.add(blocks(data));
		out.add(imports(data));
		out.add(risky(data));
		out.add(strings(data));
		out.add(findings(data));
		out.add(history(data));
		return out;
	}

	private static Section table(String title, String text, List<String> header,
			List<List<String>> rows) {
		int omitted = Math.max(0, rows.size() - ReportData.MAX_ROWS);
		return new Section(title, text, header,
			rows.subList(0, Math.min(rows.size(), ReportData.MAX_ROWS)), omitted);
	}

	private static Section program(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		data.facts().forEach((label, value) -> rows.add(List.of(label, value)));
		rows.add(List.of("Entry points", String.valueOf(data.array("entryPoints").size())));
		return table("Program", null, List.of("Property", "Value"), rows);
	}

	private static Section blocks(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		for (JsonElement b : data.array("blocks")) {
			rows.add(List.of(ReportData.field(b, "name"),
				ReportData.field(b, "start") + " – " + ReportData.field(b, "end"),
				ReportData.field(b, "size"), ReportData.field(b, "permissions"),
				ReportData.field(b, "entropy")));
		}
		return table("Sections", "Entropy near 8 bits per byte suggests packed or encrypted data.",
			List.of("Name", "Range", "Size", "Permissions", "Entropy"), rows);
	}

	private static Section imports(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		for (JsonElement lib : data.array("imports")) {
			JsonElement functions = lib.getAsJsonObject().get("functions");
			int count = functions != null && functions.isJsonArray() ? functions.getAsJsonArray().size() : 0;
			rows.add(List.of(ReportData.field(lib, "library"), String.valueOf(count)));
		}
		return table("Imports", null, List.of("Library", "Functions"), rows);
	}

	private static Section risky(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		for (JsonElement api : data.array("riskyApis")) {
			rows.add(List.of(ReportData.field(api, "name"), ReportData.field(api, "library"),
				ReportData.field(api, "category")));
		}
		return table("Notable imported functions", rows.isEmpty() ? "None found." : null,
			List.of("Function", "Library", "Category"), rows);
	}

	private static Section strings(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		for (JsonElement s : data.array("notableStrings")) {
			rows.add(List.of(ReportData.field(s, "address"), ReportData.field(s, "kind"),
				ReportData.field(s, "value")));
		}
		return table("Notable strings", rows.isEmpty() ? "None found." : null,
			List.of("Address", "Kind", "Value"), rows);
	}

	private static Section findings(ReportData data) {
		if (data.scan() == null) {
			return new Section("Findings",
				"This program hasn't been scanned. Run scan.run to add findings.", List.of(),
				List.of(), 0);
		}
		Map<String, Long> counts = data.counts();
		String text = data.scan().findings().size() + " findings: " + counts.get("high") +
			" high, " + counts.get("medium") + " medium, " + counts.get("low") +
			" low. Scan " + data.scan().scanId() + " of revision " + data.scan().revision() +
			", " + data.scan().time() + ".";
		List<List<String>> rows = new ArrayList<>();
		for (Finding f : data.scan().findings()) {
			rows.add(List.of(f.severity(), f.confidence(), f.ruleId(),
				f.function() == null ? "" : f.function(), f.address(), f.message()));
		}
		return table("Findings", text,
			List.of("Severity", "Confidence", "Rule", "Function", "Address", "Message"), rows);
	}

	private static Section history(ReportData data) {
		List<List<String>> rows = new ArrayList<>();
		for (JournalEntry e : data.history()) {
			rows.add(List.of(e.time(), e.actor(), e.op(), e.summary() == null ? "" : e.summary()));
		}
		return table("History", rows.isEmpty()
				? "No recorded changes, notes or scans yet."
				: "Renames, comments, scans and other recorded work, newest first.",
			List.of("Time", "By", "Operation", "Summary"), rows);
	}
}
