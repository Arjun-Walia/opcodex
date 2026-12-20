/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;

import ghidra.program.model.address.Address;
import ghidra.program.model.listing.*;
import ghidra.program.model.symbol.*;
import ghidra.util.exception.CancelledException;
import ghidra.util.task.TaskMonitor;

/**
 * Finds call instructions and the name of the function each one calls, through thunks and
 * import table pointers, without decompiling anything.
 */
final class CallSites {

	/** A call instruction and its resolved callee name (normalized). */
	record CallSite(Address address, String callee, Function caller) {
	}

	private static final int MAX_HOPS = 4;

	private CallSites() {
	}

	/** Calls in {@code functions} whose normalized callee name is in {@code names}. */
	static Map<Function, List<CallSite>> find(Program program, Collection<Function> functions,
			Set<String> names, TaskMonitor monitor) throws CancelledException {
		Map<Function, List<CallSite>> out = new TreeMap<>(
			Comparator.comparing(Function::getEntryPoint));
		Listing listing = program.getListing();
		for (Function function : functions) {
			monitor.checkCancelled();
			for (Instruction instruction : listing.getInstructions(function.getBody(), true)) {
				if (!instruction.getFlowType().isCall()) {
					continue;
				}
				String callee = callee(program, instruction);
				if (callee != null && names.contains(callee)) {
					out.computeIfAbsent(function, f -> new ArrayList<>())
							.add(new CallSite(instruction.getAddress(), callee, function));
				}
			}
		}
		return out;
	}

	/** The normalized name of the function a call instruction reaches, or null. */
	static String callee(Program program, Instruction call) {
		for (Reference ref : call.getReferencesFrom()) {
			RefType type = ref.getReferenceType();
			if (type.isCall() || type.isRead() || type.isIndirect() || type.isData()) {
				String name = resolve(program, ref.getToAddress(), 0);
				if (name != null) {
					return name;
				}
			}
		}
		for (Address flow : call.getFlows()) {
			String name = resolve(program, flow, 0);
			if (name != null) {
				return name;
			}
		}
		return null;
	}

	private static String resolve(Program program, Address target, int hops) {
		if (target == null || hops > MAX_HOPS) {
			return null;
		}
		Function function = program.getFunctionManager().getFunctionAt(target);
		if (function != null) {
			Function real = function.isThunk() ? function.getThunkedFunction(true) : function;
			return normalize((real == null ? function : real).getName());
		}
		if (target.isExternalAddress()) {
			Symbol symbol = program.getSymbolTable().getPrimarySymbol(target);
			return symbol == null ? null : normalize(symbol.getName());
		}
		// An import table slot: a pointer whose reference leads to the external function.
		for (Reference ref : program.getReferenceManager().getReferencesFrom(target)) {
			String name = resolve(program, ref.getToAddress(), hops + 1);
			if (name != null) {
				return name;
			}
		}
		return null;
	}

	/** Drops import and decoration prefixes so __imp__strcpy and _strcpy@8 match strcpy. */
	static String normalize(String name) {
		String out = name;
		for (String prefix : List.of("__imp_", "_imp__", "__imp__")) {
			if (out.startsWith(prefix)) {
				out = out.substring(prefix.length());
			}
		}
		int at = out.lastIndexOf('@');
		if (at > 0 && out.substring(at + 1).matches("\\d+")) {
			out = out.substring(0, at);
		}
		if (!out.startsWith("??")) {
			while (out.length() > 1 && out.startsWith("_") && !out.startsWith("_Z")) {
				out = out.substring(1);
			}
		}
		return out;
	}
}
