/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.io.IOException;
import java.util.List;

import com.google.gson.JsonObject;

import ghidra.program.model.listing.Program;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.report.ReportData;
import io.opcodex.engine.report.Reports;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.scan.ScanStore;
import io.opcodex.engine.spi.EngineServices;
import io.opcodex.engine.workspace.ProgramHandle;

/** Triage and findings reports in Markdown and self-contained HTML. */
final class ReportOps {

	private ReportOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject params = FunctionOps.programParam();
		Schemas.property(params, "format",
			Schemas.enumOf("markdown (default) or html.", "markdown", "html"), false);
		Schemas.property(params, "scanId",
			Schemas.string("Scan whose findings to include; the newest if omitted."), false);
		Schemas.property(params, "historyLimit",
			Schemas.integer("Most history entries to include (default 200).", 0, 2000), false);
		return List.of(new Operation("report.generate",
			"Writes a report of a program: triage summary, scan findings and recorded history " +
				"(renames, comments, scans), as Markdown or as one self-contained HTML file.",
			OperationClass.READ, params, Schemas.any("Report text and a suggested file name."),
			(ctx, p) -> generate(services, p)));
	}

	private static JsonObject generate(EngineServices services, JsonObject params)
			throws RpcException {
		String programId = Params.requireString(params, "programId");
		ProgramHandle handle = services.workspace().get(programId);
		Program program = handle.program();
		String format = Params.string(params, "format") == null ? "markdown"
				: Params.string(params, "format");
		ReportData data = new ReportData(program.getDomainFile().getName(), programId,
			program.getExecutableSHA256(), SummaryOps.summary(program), scan(services, params,
				programId),
			history(services, programId, Params.integer(params, "historyLimit", 200)),
			JournalEntry.now());
		boolean html = format.equals("html");
		JsonObject out = new JsonObject();
		out.addProperty("format", format);
		out.addProperty("mediaType", html ? "text/html" : "text/markdown");
		out.addProperty("fileName", fileName(program.getDomainFile().getName(), html));
		out.addProperty("content", html ? Reports.html(data) : Reports.markdown(data));
		return out;
	}

	private static ReportData.ScanInfo scan(EngineServices services, JsonObject params,
			String programId) throws RpcException {
		String scanId = Params.string(params, "scanId");
		try {
			ScanStore.Saved saved = ScanOps.load(services, programId, scanId);
			return new ReportData.ScanInfo(saved.scanId(), saved.time(), saved.revision(),
				saved.findings());
		}
		catch (RpcException e) {
			if (e.code() == ErrorCode.NOT_FOUND && scanId == null) {
				return null; // Not scanned yet: the report says so.
			}
			throw e;
		}
	}

	private static List<JournalEntry> history(EngineServices services, String programId,
			int limit) throws RpcException {
		try {
			List<JournalEntry> entries =
				services.journal().newestFirst(e -> e.programId().equals(programId));
			return entries.subList(0, Math.min(limit, entries.size()));
		}
		catch (IOException e) {
			throw new RpcException(ErrorCode.ENGINE_ERROR, "Couldn't read the history.");
		}
	}

	/** A safe file name for saving the report: the program name without path characters. */
	static String fileName(String programName, boolean html) {
		String base = programName.replaceAll("[^A-Za-z0-9._-]", "_");
		if (base.isBlank() || base.startsWith(".")) {
			base = "program" + base;
		}
		return base + "-report." + (html ? "html" : "md");
	}
}
