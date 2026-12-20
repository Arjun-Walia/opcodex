/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ghidra.program.model.pcode.PcodeOp;
import ghidra.program.model.pcode.Varnode;
import io.opcodex.engine.scan.Detectors.Call;
import io.opcodex.engine.scan.Detectors.CallDetector;

/** Detectors that judge a call by its callee and the p-code of its arguments. */
final class CallRules {

	private CallRules() {
	}

	private static String text(JsonObject entry, String key, String fallback) {
		return entry.has(key) ? entry.get(key).getAsString() : fallback;
	}

	/** Calls to functions that are dangerous by themselves, with optional argument conditions. */
	record Dangerous(Rule rule, Map<String, JsonObject> entries) implements CallDetector {
		Dangerous(Rule rule) {
			this(rule, Detectors.byName(rule, "calls"));
		}

		@Override
		public Set<String> targets() {
			return entries.keySet();
		}

		@Override
		public void check(Call call, List<Finding> out) {
			JsonObject entry = entries.get(call.callee());
			JsonObject evidence = new JsonObject();
			OptionalInt commandArg = Detectors.indexFor(entry, "argNotConstant", call.callee());
			if (commandArg.isPresent()) {
				Varnode arg = call.arg(commandArg.getAsInt());
				if (arg == null || PcodeFacts.isConstant(arg)) {
					return;
				}
				evidence = Detectors.argEvidence(commandArg.getAsInt(), arg);
			}
			OptionalInt formatArg = Detectors.indexFor(entry, "formatArgByName", call.callee());
			if (formatArg.isPresent()) {
				String format = formatAt(call, formatArg.getAsInt());
				if (format == null || !Pattern.compile("%" + "(?!\\d)" + text(entry,
					"formatMatches", "s").replaceFirst("^%", "")).matcher(format).find()) {
					return;
				}
				evidence.addProperty("format", format);
			}
			out.add(Detectors.atCall(rule, call, text(entry, "severity", rule.severity()),
				text(entry, "confidence", rule.confidence()),
				text(entry, "message", "Call to {callee}."), evidence));
		}

		private static String formatAt(Call call, int index) {
			Varnode arg = call.arg(index);
			return arg == null ? null : PcodeFacts.stringAt(call.program(), arg);
		}
	}

	/** printf-family calls whose format argument isn't a constant. */
	record FormatString(Rule rule, Map<String, JsonObject> entries) implements CallDetector {
		FormatString(Rule rule) {
			this(rule, Detectors.byName(rule, "calls"));
		}

		@Override
		public Set<String> targets() {
			return entries.keySet();
		}

		@Override
		public void check(Call call, List<Finding> out) {
			int index = entries.get(call.callee()).get("formatArg").getAsInt();
			Varnode format = call.arg(index);
			if (format == null || PcodeFacts.isConstant(format)) {
				return;
			}
			out.add(Detectors.atCall(rule, call, rule.severity(), rule.confidence(),
				"The format argument of {callee} isn't a constant string.",
				Detectors.argEvidence(index, format)));
		}
	}

	/** Allocations whose size is computed by unchecked arithmetic on non-constants. */
	record AllocSize(Rule rule, Map<String, JsonObject> entries, Set<Integer> arithmetic)
			implements CallDetector {
		AllocSize(Rule rule) {
			this(rule, Detectors.byName(rule, "calls"), opcodes(rule));
		}

		private static Set<Integer> opcodes(Rule rule) {
			Set<Integer> out = new HashSet<>();
			for (JsonElement name : rule.config().getAsJsonArray("arithmetic")) {
				try {
					out.add(PcodeOp.getOpcode(name.getAsString()));
				}
				catch (ghidra.program.model.lang.UnknownInstructionException e) {
					throw new IllegalArgumentException(rule.id() + ": unknown p-code op " + name);
				}
			}
			return out;
		}

		@Override
		public Set<String> targets() {
			return entries.keySet();
		}

		@Override
		public void check(Call call, List<Finding> out) {
			for (JsonElement index : entries.get(call.callee()).getAsJsonArray("sizeArgs")) {
				Varnode size = call.arg(index.getAsInt());
				PcodeOp computed = size == null ? null : PcodeFacts.arithmetic(size, arithmetic);
				if (computed == null || PcodeFacts.isCompared(call.high(), size)) {
					continue;
				}
				JsonObject evidence = Detectors.argEvidence(index.getAsInt(), size);
				evidence.addProperty("sizeComputation", PcodeFacts.text(computed));
				out.add(Detectors.atCall(rule, call, rule.severity(), rule.confidence(),
					"The size passed to {callee} is computed with " + computed.getMnemonic() +
						" and never checked, so it can wrap around.",
					evidence));
				return;
			}
		}
	}

	/** Copies whose size isn't a constant; lower confidence when the size is compared first. */
	record CopySize(Rule rule, Map<String, JsonObject> entries) implements CallDetector {
		CopySize(Rule rule) {
			this(rule, Detectors.byName(rule, "calls"));
		}

		@Override
		public Set<String> targets() {
			return entries.keySet();
		}

		@Override
		public void check(Call call, List<Finding> out) {
			int index = entries.get(call.callee()).get("sizeArg").getAsInt();
			Varnode size = call.arg(index);
			if (size == null || PcodeFacts.isConstant(size)) {
				return;
			}
			boolean compared = PcodeFacts.isCompared(call.high(), size);
			JsonObject evidence = Detectors.argEvidence(index, size);
			evidence.addProperty("sizeCompared", compared);
			out.add(Detectors.atCall(rule, call, rule.severity(),
				compared ? "low" : rule.confidence(),
				"{callee} copies a number of bytes that isn't a constant" +
					(compared ? " (it is compared somewhere first)." : "."),
				evidence));
		}
	}

	/** In functions that read input: sizes from memory or calls, used with no comparison. */
	record UncheckedLength(Rule rule, Set<String> sources, Map<String, JsonObject> sinks)
			implements CallDetector {
		UncheckedLength(Rule rule) {
			this(rule, sourceNames(rule), Detectors.byName(rule, "sinks"));
		}

		private static Set<String> sourceNames(Rule rule) {
			Set<String> out = new HashSet<>();
			rule.config().getAsJsonArray("sources")
					.forEach(name -> out.add(CallSites.normalize(name.getAsString())));
			return out;
		}

		@Override
		public Set<String> targets() {
			Set<String> out = new HashSet<>(sources);
			out.addAll(sinks.keySet());
			return out;
		}

		@Override
		public void check(Call call, List<Finding> out) {
			JsonObject sink = sinks.get(call.callee());
			if (sink == null || Collections.disjoint(call.calleesInFunction(), sources)) {
				return;
			}
			int index = sink.get("sizeArg").getAsInt();
			Varnode size = call.arg(index);
			if (size == null || PcodeFacts.isConstant(size) || !PcodeFacts.comesFromInput(size) ||
				PcodeFacts.isCompared(call.high(), size)) {
				return;
			}
			JsonObject evidence = Detectors.argEvidence(index, size);
			List<String> read = call.calleesInFunction().stream().filter(sources::contains)
					.sorted().toList();
			evidence.addProperty("inputCalls", String.join(", ", read));
			out.add(Detectors.atCall(rule, call, rule.severity(), rule.confidence(),
				"The size passed to {callee} is read at run time after " + String.join(", ", read) +
					" and never compared against a limit.",
				evidence));
		}
	}
}
