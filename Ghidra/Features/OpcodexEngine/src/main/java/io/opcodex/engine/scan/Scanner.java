/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;

import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.program.model.pcode.*;
import ghidra.util.Msg;
import ghidra.util.exception.CancelledException;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.scan.CallSites.CallSite;
import io.opcodex.engine.scan.Detectors.Call;
import io.opcodex.engine.scan.Detectors.CallDetector;
import io.opcodex.engine.scan.Detectors.DataDetector;

/**
 * Runs rules over a program. Call rules decompile only the functions that call something a
 * rule names, found from call instructions first, so large programs scan quickly. The result
 * depends only on the program and the rules.
 */
public final class Scanner {

	/** Decompiles one function to high p-code; null when it can't. */
	@FunctionalInterface
	public interface Decompiler {
		HighFunction decompile(Function function) throws Exception;
	}

	/** Findings plus what was looked at. */
	public record Result(List<Finding> findings, int functionsScanned, int functionsDecompiled,
			List<String> skipped) {
	}

	private final RuleSet rules;

	public Scanner(RuleSet rules) {
		this.rules = rules;
	}

	/** Scans {@code scope}, or every function of the program when {@code scope} is null. */
	public Result scan(Program program, List<Function> scope, Decompiler decompiler,
			TaskMonitor monitor) throws CancelledException {
		boolean whole = scope == null;
		List<Function> functions = whole ? allFunctions(program) : List.copyOf(scope);
		List<CallDetector> calls = new ArrayList<>();
		List<DataDetector> data = new ArrayList<>();
		for (Rule rule : rules.all()) {
			if (Detectors.isCallKind(rule.kind())) {
				calls.add(Detectors.callDetector(rule));
			}
			else {
				data.add(Detectors.dataDetector(rule));
			}
		}
		List<Finding> findings = new ArrayList<>();
		monitor.setMessage("Finding calls");
		Set<String> targets = new HashSet<>();
		calls.forEach(d -> targets.addAll(d.targets()));
		Map<Function, List<CallSite>> sites = CallSites.find(program, functions, targets, monitor);
		List<String> skipped = new ArrayList<>();
		int decompiled = checkCalls(program, sites, calls, decompiler, monitor, findings, skipped);
		monitor.setMessage("Checking data and constants");
		for (DataDetector detector : data) {
			detector.scan(program, functions, whole, monitor, findings);
		}
		findings.sort(Finding.ORDER);
		return new Result(List.copyOf(findings), functions.size(), decompiled,
			List.copyOf(skipped));
	}

	private static List<Function> allFunctions(Program program) {
		List<Function> out = new ArrayList<>();
		for (Function f : program.getFunctionManager().getFunctions(true)) {
			if (!f.isExternal() && !f.isThunk()) {
				out.add(f);
			}
		}
		return out;
	}

	private int checkCalls(Program program, Map<Function, List<CallSite>> sites,
			List<CallDetector> detectors, Decompiler decompiler, TaskMonitor monitor,
			List<Finding> findings, List<String> skipped) throws CancelledException {
		monitor.initialize(sites.size());
		monitor.setMessage("Decompiling " + sites.size() + " functions with calls to check");
		int decompiled = 0;
		for (Map.Entry<Function, List<CallSite>> entry : sites.entrySet()) {
			monitor.checkCancelled();
			Function function = entry.getKey();
			HighFunction high = decompile(decompiler, function);
			monitor.incrementProgress(1);
			if (high == null) {
				skipped.add(function.getEntryPoint().toString());
				continue;
			}
			decompiled++;
			Set<String> callees = new HashSet<>();
			entry.getValue().forEach(site -> callees.add(site.callee()));
			for (CallSite site : entry.getValue()) {
				PcodeOp op = callOp(high, site);
				if (op == null) {
					continue;
				}
				Call call = new Call(program, high, function, site, op, Set.copyOf(callees));
				for (CallDetector detector : detectors) {
					if (detector.targets().contains(site.callee())) {
						detector.check(call, findings);
					}
				}
			}
		}
		return decompiled;
	}

	private static HighFunction decompile(Decompiler decompiler, Function function)
			throws CancelledException {
		try {
			return decompiler.decompile(function);
		}
		catch (CancelledException e) {
			throw e;
		}
		catch (Exception e) {
			Msg.debug(Scanner.class, "Skipping " + function.getName() + ": " + e.getMessage());
			return null;
		}
	}

	/** The high p-code CALL or CALLIND made by the instruction at the call site. */
	private static PcodeOp callOp(HighFunction high, CallSite site) {
		Iterator<PcodeOpAST> ops = high.getPcodeOps(site.address());
		while (ops.hasNext()) {
			PcodeOpAST op = ops.next();
			if (op.getOpcode() == PcodeOp.CALL || op.getOpcode() == PcodeOp.CALLIND) {
				return op;
			}
		}
		return null;
	}
}
