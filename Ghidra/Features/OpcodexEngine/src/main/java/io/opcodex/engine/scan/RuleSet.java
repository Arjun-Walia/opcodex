/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import com.google.gson.*;

/** The rules shipped with the engine, listed in {@code rules/index.json}. */
public final class RuleSet {

	static final String BASE = "/io/opcodex/engine/scan/rules/";
	static final Set<String> KINDS = Set.of(Detectors.DANGEROUS_CALL, Detectors.FORMAT_STRING,
		Detectors.ALLOC_SIZE, Detectors.COPY_SIZE, Detectors.UNCHECKED_LENGTH,
		Detectors.SECRET_STRINGS, Detectors.CRYPTO_CONSTANTS);

	private final List<Rule> rules;

	public RuleSet(List<Rule> rules) {
		Set<String> ids = new HashSet<>();
		for (Rule rule : rules) {
			if (!ids.add(rule.id())) {
				throw new IllegalArgumentException("Duplicate rule id " + rule.id());
			}
			if (!KINDS.contains(rule.kind())) {
				throw new IllegalArgumentException(rule.id() + ": unknown kind " + rule.kind());
			}
		}
		this.rules = rules.stream().sorted(Comparator.comparing(Rule::id)).toList();
	}

	/** Loads the built-in rules. */
	public static RuleSet builtIn() throws IOException {
		JsonObject index = read("index.json");
		List<Rule> rules = new ArrayList<>();
		for (JsonElement file : index.getAsJsonArray("rules")) {
			rules.add(Rule.fromJson(read(file.getAsString())));
		}
		return new RuleSet(rules);
	}

	private static JsonObject read(String name) throws IOException {
		if (!name.matches("[a-z0-9-]+\\.json")) {
			throw new IOException("Bad rule file name: " + name);
		}
		try (InputStream in = RuleSet.class.getResourceAsStream(BASE + name)) {
			if (in == null) {
				throw new IOException("Missing rule file " + name);
			}
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8))
					.getAsJsonObject();
		}
		catch (JsonParseException | IllegalStateException e) {
			throw new IOException("Rule file " + name + " isn't valid JSON", e);
		}
	}

	public List<Rule> all() {
		return rules;
	}

	public Optional<Rule> find(String id) {
		return rules.stream().filter(r -> r.id().equals(id)).findFirst();
	}

	/** Only the rules with these ids; all of them when {@code ids} is empty. */
	public RuleSet select(Collection<String> ids) {
		if (ids.isEmpty()) {
			return this;
		}
		for (String id : ids) {
			if (find(id).isEmpty()) {
				throw new IllegalArgumentException("No rule " + id);
			}
		}
		return new RuleSet(rules.stream().filter(r -> ids.contains(r.id())).toList());
	}
}
