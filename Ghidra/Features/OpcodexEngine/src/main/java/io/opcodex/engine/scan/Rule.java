/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.Objects;
import java.util.Set;

import com.google.gson.JsonObject;

/**
 * One scanning rule, read from a versioned JSON data file. {@code kind} selects the detector;
 * {@code config} holds the kind-specific data (function names, argument positions, patterns).
 */
public record Rule(String id, String name, int version, String kind, String severity,
		String confidence, String cwe, String shortDescription, String fullDescription,
		String help, JsonObject config) {

	public static final Set<String> SEVERITIES = Set.of("high", "medium", "low");
	public static final Set<String> CONFIDENCES = Set.of("high", "medium", "low");

	public Rule {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(kind, "kind");
		if (!SEVERITIES.contains(severity)) {
			throw new IllegalArgumentException(id + ": severity must be high, medium or low");
		}
		if (!CONFIDENCES.contains(confidence)) {
			throw new IllegalArgumentException(id + ": confidence must be high, medium or low");
		}
		config = config.deepCopy();
	}

	/** Reads a rule file; throws IllegalArgumentException with the problem when it's invalid. */
	public static Rule fromJson(JsonObject json) {
		try {
			return new Rule(text(json, "id"), text(json, "name"), json.get("version").getAsInt(),
				text(json, "kind"), text(json, "severity"), text(json, "confidence"),
				json.has("cwe") ? json.get("cwe").getAsString() : null,
				text(json, "shortDescription"), text(json, "fullDescription"), text(json, "help"),
				json);
		}
		catch (NullPointerException | IllegalStateException | UnsupportedOperationException |
				NumberFormatException e) {
			throw new IllegalArgumentException("Invalid rule: " + e.getMessage(), e);
		}
	}

	private static String text(JsonObject json, String key) {
		if (!json.has(key) || !json.get(key).isJsonPrimitive()) {
			throw new IllegalArgumentException("rule field " + key + " is missing");
		}
		return json.get(key).getAsString();
	}

	/** The rule's description for clients: everything but the detector data. */
	public JsonObject describe() {
		JsonObject out = new JsonObject();
		out.addProperty("id", id);
		out.addProperty("name", name);
		out.addProperty("version", version);
		out.addProperty("kind", kind);
		out.addProperty("severity", severity);
		out.addProperty("confidence", confidence);
		if (cwe != null) {
			out.addProperty("cwe", cwe);
		}
		out.addProperty("shortDescription", shortDescription);
		out.addProperty("fullDescription", fullDescription);
		out.addProperty("help", help);
		return out;
	}
}
