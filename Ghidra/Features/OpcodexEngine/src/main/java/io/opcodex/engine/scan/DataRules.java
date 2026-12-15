/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ghidra.program.model.address.Address;
import ghidra.program.model.data.StringDataInstance;
import ghidra.program.model.listing.*;
import ghidra.program.model.mem.Memory;
import ghidra.program.model.mem.MemoryBlock;
import ghidra.program.model.scalar.Scalar;
import ghidra.program.model.symbol.Reference;
import ghidra.program.util.DefinedStringIterator;
import ghidra.util.exception.CancelledException;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.scan.Detectors.DataDetector;

/** Detectors that read program data and instruction constants instead of calls. */
final class DataRules {

	private static final int MAX_STRINGS = 200_000;
	private static final int MAX_SHOWN = 120;

	private DataRules() {
	}

	private static Function referencingFunction(Program program, Address address) {
		Function first = null;
		for (Reference ref : program.getReferenceManager().getReferencesTo(address)) {
			Function f = program.getFunctionManager().getFunctionContaining(ref.getFromAddress());
			if (f != null && (first == null || f.getEntryPoint().compareTo(first.getEntryPoint()) < 0)) {
				first = f;
			}
		}
		return first;
	}

	private static Finding at(Rule rule, Function function, Address address, String confidence,
			String message, JsonObject evidence) {
		return new Finding(rule.id(), rule.severity(), confidence,
			function == null ? null : function.getName(true),
			function == null ? null : function.getEntryPoint().toString(), address.toString(),
			message, evidence);
	}

	/** Strings that look like keys, tokens and passwords, or are long and random. */
	record Secrets(Rule rule, List<Map.Entry<Pattern, JsonObject>> patterns, JsonObject entropy,
			Pattern charset) implements DataDetector {

		Secrets(Rule rule) {
			this(rule, compile(rule), rule.config().getAsJsonObject("entropy"),
				Pattern.compile(rule.config().getAsJsonObject("entropy").get("charset").getAsString()));
		}

		private static List<Map.Entry<Pattern, JsonObject>> compile(Rule rule) {
			List<Map.Entry<Pattern, JsonObject>> out = new ArrayList<>();
			for (JsonElement p : rule.config().getAsJsonArray("patterns")) {
				JsonObject entry = p.getAsJsonObject();
				out.add(Map.entry(Pattern.compile(entry.get("regex").getAsString()), entry));
			}
			return out;
		}

		@Override
		public void scan(Program program, Collection<Function> scope, boolean wholeProgram,
				TaskMonitor monitor, List<Finding> out) throws CancelledException {
			Set<Function> inScope = new HashSet<>(scope);
			int count = 0;
			for (Data data : DefinedStringIterator.forProgram(program)) {
				monitor.checkCancelled();
				if (++count > MAX_STRINGS) {
					return;
				}
				String value = StringDataInstance.getStringDataInstance(data).getStringValue();
				if (value == null || value.length() < 6) {
					continue;
				}
				Function user = referencingFunction(program, data.getAddress());
				if (!wholeProgram && (user == null || !inScope.contains(user))) {
					continue;
				}
				Finding finding = check(data.getAddress(), value, user);
				if (finding != null) {
					out.add(finding);
				}
			}
		}

		private Finding check(Address address, String value, Function user) {
			for (Map.Entry<Pattern, JsonObject> pattern : patterns) {
				Matcher m = pattern.getKey().matcher(value);
				if (m.find()) {
					String label = pattern.getValue().get("label").getAsString();
					return at(rule, user, address, pattern.getValue().get("confidence").getAsString(),
						"This string looks like a " + label + ".", evidence(label, value, m.group()));
				}
			}
			String token = value.strip();
			int min = entropy.get("minLength").getAsInt();
			int max = entropy.get("maxLength").getAsInt();
			if (token.length() < min || token.length() > max || !charset.matcher(token).matches() ||
				!mixed(token)) {
				return null;
			}
			double bits = bitsPerChar(token);
			if (bits < entropy.get("minBitsPerChar").getAsDouble()) {
				return null;
			}
			JsonObject ev = evidence("high-entropy string", value, token);
			ev.addProperty("bitsPerChar", Math.round(bits * 100) / 100.0);
			return at(rule, user, address, entropy.get("confidence").getAsString(),
				"This string is long and random-looking, like an encoded key or token.", ev);
		}

		/** Letters and digits both present: excludes words, numbers and padding. */
		private static boolean mixed(String token) {
			return token.chars().anyMatch(Character::isDigit) &&
				token.chars().anyMatch(Character::isUpperCase) &&
				token.chars().anyMatch(Character::isLowerCase);
		}

		private static JsonObject evidence(String label, String value, String match) {
			JsonObject ev = new JsonObject();
			ev.addProperty("kind", label);
			ev.addProperty("length", value.length());
			ev.addProperty("excerpt", redact(match));
			return ev;
		}

		/** Shows enough to find the secret, not enough to use it. */
		static String redact(String match) {
			String clipped = match.length() > MAX_SHOWN ? match.substring(0, MAX_SHOWN) : match;
			if (clipped.length() <= 12) {
				return clipped.substring(0, Math.min(4, clipped.length())) + "…";
			}
			return clipped.substring(0, 8) + "…" + clipped.substring(clipped.length() - 4);
		}

		static double bitsPerChar(String text) {
			Map<Character, Integer> counts = new HashMap<>();
			for (char c : text.toCharArray()) {
				counts.merge(c, 1, Integer::sum);
			}
			double bits = 0;
			for (int count : counts.values()) {
				double p = (double) count / text.length();
				bits -= p * Math.log(p) / Math.log(2);
			}
			return bits;
		}
	}

	/** MD5, SHA-1, DES and RC4 constants in instructions and data tables. */
	record CryptoConstants(Rule rule, List<JsonObject> groups, Map<Long, Integer> groupOf,
			List<JsonObject> tables) implements DataDetector {

		CryptoConstants(Rule rule) {
			this(rule, objects(rule, "scalarGroups"), index(objects(rule, "scalarGroups")),
				objects(rule, "tables"));
		}

		private static List<JsonObject> objects(Rule rule, String key) {
			List<JsonObject> out = new ArrayList<>();
			rule.config().getAsJsonArray(key).forEach(e -> out.add(e.getAsJsonObject()));
			return out;
		}

		private static Map<Long, Integer> index(List<JsonObject> groups) {
			Map<Long, Integer> out = new HashMap<>();
			for (int g = 0; g < groups.size(); g++) {
				for (JsonElement value : groups.get(g).getAsJsonArray("values")) {
					out.put(Long.decode(value.getAsString()), g);
				}
			}
			return out;
		}

		@Override
		public void scan(Program program, Collection<Function> scope, boolean wholeProgram,
				TaskMonitor monitor, List<Finding> out) throws CancelledException {
			for (Function function : scope) {
				monitor.checkCancelled();
				scanFunction(program, function, out);
			}
			if (wholeProgram) {
				scanTables(program, monitor, out);
			}
		}

		private void scanFunction(Program program, Function function, List<Finding> out) {
			Map<Integer, SortedMap<Long, Address>> seen = new TreeMap<>();
			for (Instruction instruction : program.getListing().getInstructions(function.getBody(), true)) {
				for (int i = 0; i < instruction.getNumOperands(); i++) {
					for (Object operand : instruction.getOpObjects(i)) {
						if (operand instanceof Scalar scalar) {
							long value = scalar.getUnsignedValue() & 0xffffffffL;
							Integer group = groupOf.get(value);
							if (group != null) {
								seen.computeIfAbsent(group, g -> new TreeMap<>())
										.putIfAbsent(value, instruction.getAddress());
							}
						}
					}
				}
			}
			for (Map.Entry<Integer, SortedMap<Long, Address>> hit : seen.entrySet()) {
				JsonObject group = groups.get(hit.getKey());
				if (hit.getValue().size() >= group.get("minMatches").getAsInt()) {
					out.add(scalarFinding(function, group, hit.getValue()));
				}
			}
		}

		private Finding scalarFinding(Function function, JsonObject group,
				SortedMap<Long, Address> values) {
			String algorithm = group.get("algorithm").getAsString();
			JsonObject ev = new JsonObject();
			ev.addProperty("algorithm", algorithm);
			ev.addProperty("constants", String.join(", ", values.keySet().stream()
					.map(v -> String.format("0x%08x", v)).toList()));
			Address first = Collections.min(values.values());
			return at(rule, function, first, rule.confidence(),
				function.getName(true) + " uses " + algorithm + " constants.", ev);
		}

		private void scanTables(Program program, TaskMonitor monitor, List<Finding> out)
				throws CancelledException {
			Memory memory = program.getMemory();
			for (JsonObject table : tables) {
				byte[] bytes = HexFormat.of().parseHex(table.get("hex").getAsString());
				for (MemoryBlock block : memory.getBlocks()) {
					monitor.checkCancelled();
					if (!block.isInitialized() || block.isExecute() && !block.isRead()) {
						continue;
					}
					Address hit = memory.findBytes(block.getStart(), block.getEnd(), bytes, null,
						true, monitor);
					if (hit != null) {
						out.add(tableFinding(program, table, hit));
						break;
					}
				}
			}
		}

		private Finding tableFinding(Program program, JsonObject table, Address hit) {
			JsonObject ev = new JsonObject();
			ev.addProperty("algorithm", table.get("algorithm").getAsString());
			ev.addProperty("table", table.get("description").getAsString());
			String confidence = table.has("confidence") ? table.get("confidence").getAsString()
					: rule.confidence();
			return at(rule, referencingFunction(program, hit), hit, confidence,
				"The program contains the " + table.get("description").getAsString() + ".", ev);
		}
	}
}
