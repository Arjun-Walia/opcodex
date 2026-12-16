/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.io.IOException;
import java.util.*;

import com.google.gson.*;

import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.jobs.Job;
import io.opcodex.engine.journal.Journal;
import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.scan.*;
import io.opcodex.engine.scan.Scanner;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;
import io.opcodex.engine.workspace.ProgramHandle;
import io.opcodex.engine.workspace.Workspace;

/** Vulnerability-pattern scanning with readable rules, saved results and SARIF output. */
final class ScanOps {

	static final String RUN = "scan.run";
	static final String SCANNER_VERSION = "1.0.0";
	static final int MAX_FUNCTIONS = 10_000;

	private ScanOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject run = FunctionOps.programParam();
		Schemas.property(run, "functions", array("Addresses inside the functions to scan. " +
			"Omit to scan the whole program."), false);
		Schemas.property(run, "rules", array("Rule ids to run (see scan.rules). Omit for all."),
			false);
		Schemas.property(run, "timeoutSec",
			Schemas.integer("Give up on one function after this many seconds (default 30).", 1, 600),
			false);
		Schemas.property(run, "background", Schemas.bool("Return a cancellable job."), false);

		JsonObject results = Paging.addTo(FunctionOps.programParam());
		Schemas.property(results, "scanId", Schemas.string("Scan id; the newest scan if omitted."),
			false);
		Schemas.property(results, "severity",
			Schemas.enumOf("Only findings of this severity.", "high", "medium", "low"), false);

		JsonObject sarif = FunctionOps.programParam();
		Schemas.property(sarif, "scanId", Schemas.string("Scan id; the newest scan if omitted."),
			false);

		return List.of(
			new Operation("scan.rules",
				"Lists the vulnerability-pattern rules with their ids, versions, severities and " +
					"descriptions.",
				OperationClass.READ, Schemas.object(), Schemas.any("Rules."),
				(ctx, params) -> rules()),
			new Operation(RUN,
				"Scans a program, or some of its functions, for vulnerability patterns: dangerous " +
					"calls, format strings, unchecked sizes, hard-coded secrets and weak crypto. " +
					"Results are saved and recorded in history.",
				OperationClass.READ, run, Schemas.any("Scan summary, or a job id."),
				(ctx, params) -> start(services, ctx, params)),
			new Operation("scan.results",
				"Lists the findings of a scan, a page at a time, in address order.",
				OperationClass.READ, results, Schemas.any("A page of findings."),
				(ctx, params) -> page(services, params)),
			new Operation("scan.sarif",
				"Returns a scan's findings as a SARIF 2.1.0 log, for code-scanning tools and CI.",
				OperationClass.READ, sarif, Schemas.any("SARIF 2.1.0 log."),
				(ctx, params) -> sarif(services, params)));
	}

	private static JsonObject array(String description) {
		JsonObject schema = new JsonObject();
		schema.addProperty("type", "array");
		schema.addProperty("description", description);
		JsonObject items = new JsonObject();
		items.addProperty("type", "string");
		schema.add("items", items);
		return schema;
	}

	static RuleSet ruleSet() throws RpcException {
		try {
			return RuleSet.builtIn();
		}
		catch (IOException | IllegalArgumentException e) {
			Msg.error(ScanOps.class, "Scan rules are unavailable", e);
			throw new RpcException(ErrorCode.ENGINE_ERROR, "The scan rules couldn't be loaded.");
		}
	}

	private static JsonArray rules() throws RpcException {
		JsonArray out = new JsonArray();
		ruleSet().all().forEach(rule -> out.add(rule.describe()));
		return out;
	}

	private static JsonObject start(EngineServices services, CallContext ctx, JsonObject params)
			throws RpcException {
		Workspace workspace = services.workspace();
		RuleSet rules = selectRules(params);
		int timeout = Params.integer(params, "timeoutSec", 30);
		ProgramHandle handle;
		Journal journal;
		ScanStore store;
		List<Function> scope;
		// Gather what the scan needs under the lock, then scan outside it so a long scan
		// doesn't block every other client.
		synchronized (workspace) {
			handle = workspace.get(Params.requireString(params, "programId"));
			journal = workspace.journal();
			store = new ScanStore(workspace.opcodexDataDir());
			scope = scope(handle.program(), params);
			if (params.has("background") && params.get("background").getAsBoolean()) {
				Job job = workspace.jobs().start(journal, RUN, handle.id(), ctx.events(),
					monitor -> run(handle, rules, scope, timeout, journal, store, ctx.actor(),
						monitor));
				JsonObject out = new JsonObject();
				out.addProperty("jobId", job.id());
				return out;
			}
		}
		try {
			return run(handle, rules, scope, timeout, journal, store, ctx.actor(),
				TaskMonitor.DUMMY);
		}
		catch (ghidra.util.exception.CancelledException e) {
			throw new RpcException(ErrorCode.CANCELLED, "The scan was cancelled.");
		}
	}

	private static RuleSet selectRules(JsonObject params) throws RpcException {
		List<String> ids = new ArrayList<>();
		if (params.has("rules") && params.get("rules").isJsonArray()) {
			for (JsonElement id : params.getAsJsonArray("rules")) {
				ids.add(id.getAsString());
			}
		}
		try {
			return ruleSet().select(ids);
		}
		catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"rules must list rule ids from scan.rules: " + e.getMessage());
		}
	}

	/** The functions to scan, or null for the whole program. */
	private static List<Function> scope(Program program, JsonObject params) throws RpcException {
		if (!params.has("functions") || !params.get("functions").isJsonArray()) {
			return null;
		}
		JsonArray addresses = params.getAsJsonArray("functions");
		if (addresses.size() > MAX_FUNCTIONS) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"functions can list at most " + MAX_FUNCTIONS + " addresses.");
		}
		Set<Function> out = new TreeSet<>(Comparator.comparing(Function::getEntryPoint));
		for (JsonElement element : addresses) {
			if (!element.isJsonPrimitive()) {
				throw new RpcException(ErrorCode.INVALID_PARAMS, "functions must list addresses.");
			}
			Address address = Params.address(program, "functions", element.getAsString());
			Function function = program.getFunctionManager().getFunctionContaining(address);
			if (function == null) {
				throw new RpcException(ErrorCode.NOT_FOUND, "No function contains " + address);
			}
			out.add(function);
		}
		return List.copyOf(out);
	}

	private static JsonObject run(ProgramHandle handle, RuleSet rules, List<Function> scope,
			int timeoutSec, Journal journal, ScanStore store, String actor, TaskMonitor monitor)
			throws RpcException, ghidra.util.exception.CancelledException {
		Program program = handle.program();
		long startRevision = handle.revision();
		DecompilerPool pool = DecompilerPool.of(handle);
		Scanner.Result result = new Scanner(rules).scan(program, scope,
			function -> pool.decompile(function, timeoutSec).getHighFunction(), monitor);
		// Findings describe the program as it was when the scan finished; flag the scan if the
		// program changed while it ran, since earlier functions may have been scanned before it.
		long revision = handle.revision();
		JsonObject stats = stats(result, scope);
		stats.addProperty("changedDuringScan", revision != startRevision);
		ScanStore.Saved saved = new ScanStore.Saved(JournalEntry.newId(), handle.id(), revision,
			JournalEntry.now(), ruleVersions(rules), result.findings(), stats);
		try {
			store.save(saved);
		}
		catch (IOException e) {
			Msg.error(ScanOps.class, "Couldn't save scan results", e);
			throw new RpcException(ErrorCode.ENGINE_ERROR, "Couldn't save the scan results.");
		}
		JsonObject target = new JsonObject();
		target.addProperty("scanId", saved.scanId());
		EditOps.append(journal, new JournalEntry(JournalEntry.newId(), JournalEntry.now(), actor,
			RUN, handle.id(), revision, revision, target, JsonNull.INSTANCE,
			counts(result.findings()), null, summary(result.findings())));
		JsonObject out = saved.stats().deepCopy();
		out.addProperty("scanId", saved.scanId());
		out.addProperty("programId", handle.id());
		out.addProperty("revision", revision);
		out.add("counts", counts(result.findings()));
		return out;
	}

	private static JsonObject ruleVersions(RuleSet rules) {
		JsonObject out = new JsonObject();
		rules.all().forEach(rule -> out.addProperty(rule.id(), rule.version()));
		return out;
	}

	private static JsonObject stats(Scanner.Result result, List<Function> scope) {
		JsonObject out = new JsonObject();
		out.addProperty("scope", scope == null ? "program" : "functions");
		out.addProperty("findingCount", result.findings().size());
		out.addProperty("functionsScanned", result.functionsScanned());
		out.addProperty("functionsDecompiled", result.functionsDecompiled());
		out.addProperty("functionsSkipped", result.skipped().size());
		return out;
	}

	static JsonObject counts(List<Finding> findings) {
		JsonObject out = new JsonObject();
		for (String severity : List.of("high", "medium", "low")) {
			out.addProperty(severity,
				findings.stream().filter(f -> f.severity().equals(severity)).count());
		}
		return out;
	}

	private static String summary(List<Finding> findings) {
		JsonObject c = counts(findings);
		return "scan: " + findings.size() + " findings (" + c.get("high") + " high, " +
			c.get("medium") + " medium, " + c.get("low") + " low)";
	}

	static ScanStore.Saved load(EngineServices services, String programId, String scanId)
			throws RpcException {
		try {
			return new ScanStore(services.workspace().opcodexDataDir()).load(programId, scanId)
					.orElseThrow(() -> new RpcException(ErrorCode.NOT_FOUND, scanId == null
							? "This program hasn't been scanned yet. Run scan.run first."
							: "No scan " + scanId + " for this program."));
		}
		catch (IllegalArgumentException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, "scanId isn't a valid scan id.");
		}
		catch (IOException e) {
			Msg.error(ScanOps.class, "Couldn't read a saved scan", e);
			throw new RpcException(ErrorCode.ENGINE_ERROR, "Couldn't read the saved scan.");
		}
	}

	private static JsonObject page(EngineServices services, JsonObject params)
			throws RpcException {
		String programId = Params.requireString(params, "programId");
		services.workspace().get(programId);
		ScanStore.Saved scan = load(services, programId, Params.string(params, "scanId"));
		String severity = Params.string(params, "severity");
		List<Finding> findings = scan.findings().stream()
				.filter(f -> severity == null || f.severity().equals(severity))
				.toList();
		int start = cursor(params);
		int end = Math.min(findings.size(), start + Paging.limit(params));
		JsonArray items = new JsonArray();
		findings.subList(Math.min(start, end), end).forEach(f -> items.add(f.toJson()));
		JsonObject out = Paging.page(items, end < findings.size() ? Integer.toString(end) : null);
		out.addProperty("scanId", scan.scanId());
		out.addProperty("revision", scan.revision());
		out.addProperty("time", scan.time());
		out.addProperty("total", findings.size());
		out.add("counts", counts(scan.findings()));
		return out;
	}

	private static int cursor(JsonObject params) throws RpcException {
		String cursor = Params.string(params, "cursor");
		if (cursor == null) {
			return 0;
		}
		try {
			return Integer.parseUnsignedInt(cursor);
		}
		catch (NumberFormatException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"cursor must be the nextCursor of a previous page.");
		}
	}

	private static JsonObject sarif(EngineServices services, JsonObject params)
			throws RpcException {
		String programId = Params.requireString(params, "programId");
		Program program = services.workspace().get(programId).program();
		ScanStore.Saved scan = load(services, programId, Params.string(params, "scanId"));
		RuleSet all = ruleSet();
		List<Rule> used = all.all().stream().filter(r -> scan.rules().has(r.id())).toList();
		Sarif.Artifact artifact = new Sarif.Artifact(program.getDomainFile().getName(), programId,
			program.getExecutableSHA256(), program.getImageBase().toString());
		return Sarif.log(artifact, used, scan.findings(), SCANNER_VERSION);
	}
}
