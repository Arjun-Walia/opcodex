/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.program.model.pcode.*;
import ghidra.util.exception.CancelledException;
import ghidra.util.task.TaskMonitor;

/** The detector kinds a rule file can name, and the shared pieces they use. */
final class Detectors {

	static final String DANGEROUS_CALL = "dangerous-call";
	static final String FORMAT_STRING = "format-string";
	static final String ALLOC_SIZE = "alloc-size";
	static final String COPY_SIZE = "copy-size";
	static final String UNCHECKED_LENGTH = "unchecked-length";
	static final String SECRET_STRINGS = "secret-strings";
	static final String CRYPTO_CONSTANTS = "crypto-constants";

	private Detectors() {
	}

	/** One decompiled call site, as a call detector sees it. */
	record Call(Program program, HighFunction high, Function function, CallSites.CallSite site,
			PcodeOp op, Set<String> calleesInFunction) {

		/** The value passed as argument {@code index} (0-based), or null if the call has fewer. */
		Varnode arg(int index) {
			return index + 1 < op.getNumInputs() ? op.getInput(index + 1) : null;
		}

		String callee() {
			return site.callee();
		}
	}

	/** Inspects call sites of the functions it names. */
	interface CallDetector {
		Rule rule();

		/** Normalized names of the functions whose calls this detector inspects. */
		Set<String> targets();

		void check(Call call, List<Finding> out);
	}

	/** Inspects program data or instructions directly. */
	interface DataDetector {
		Rule rule();

		void scan(Program program, Collection<Function> scope, boolean wholeProgram,
				TaskMonitor monitor, List<Finding> out) throws CancelledException;
	}

	static boolean isCallKind(String kind) {
		return !kind.equals(SECRET_STRINGS) && !kind.equals(CRYPTO_CONSTANTS);
	}

	static CallDetector callDetector(Rule rule) {
		return switch (rule.kind()) {
			case DANGEROUS_CALL -> new CallRules.Dangerous(rule);
			case FORMAT_STRING -> new CallRules.FormatString(rule);
			case ALLOC_SIZE -> new CallRules.AllocSize(rule);
			case COPY_SIZE -> new CallRules.CopySize(rule);
			case UNCHECKED_LENGTH -> new CallRules.UncheckedLength(rule);
			default -> throw new IllegalArgumentException("Not a call rule: " + rule.kind());
		};
	}

	static DataDetector dataDetector(Rule rule) {
		return switch (rule.kind()) {
			case SECRET_STRINGS -> new DataRules.Secrets(rule);
			case CRYPTO_CONSTANTS -> new DataRules.CryptoConstants(rule);
			default -> throw new IllegalArgumentException("Not a data rule: " + rule.kind());
		};
	}

	/** Normalized function name → the rule's entry that lists it, from a {@code calls} array. */
	static Map<String, JsonObject> byName(Rule rule, String arrayKey) {
		Map<String, JsonObject> out = new HashMap<>();
		for (JsonElement element : rule.config().getAsJsonArray(arrayKey)) {
			JsonObject entry = element.getAsJsonObject();
			for (JsonElement name : entry.getAsJsonArray("names")) {
				out.putIfAbsent(CallSites.normalize(name.getAsString()), entry);
			}
		}
		return out;
	}

	/** Looks a raw name up in a per-function map ({@code {"system": 0}}), by normalized name. */
	static OptionalInt indexFor(JsonObject entry, String mapKey, String callee) {
		if (!entry.has(mapKey)) {
			return OptionalInt.empty();
		}
		for (Map.Entry<String, JsonElement> e : entry.getAsJsonObject(mapKey).entrySet()) {
			if (CallSites.normalize(e.getKey()).equals(callee)) {
				return OptionalInt.of(e.getValue().getAsInt());
			}
		}
		return OptionalInt.empty();
	}

	/** A finding at a call site, with the evidence every call finding carries. */
	static Finding atCall(Rule rule, Call call, String severity, String confidence,
			String message, JsonObject evidence) {
		JsonObject ev = evidence == null ? new JsonObject() : evidence;
		ev.addProperty("callSite", call.site().address().toString());
		ev.addProperty("callee", call.callee());
		ev.addProperty("pcode", PcodeFacts.text(call.op()));
		return new Finding(rule.id(), severity, confidence, call.function().getName(true),
			call.function().getEntryPoint().toString(), call.site().address().toString(),
			message.replace("{callee}", call.callee()), ev);
	}

	static JsonObject argEvidence(int index, Varnode value) {
		JsonObject ev = new JsonObject();
		ev.addProperty("argument", index);
		ev.addProperty("argumentSummary", PcodeFacts.describe(value));
		return ev;
	}
}
