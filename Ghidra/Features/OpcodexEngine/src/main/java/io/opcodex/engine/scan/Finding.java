/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.Comparator;

import com.google.gson.JsonObject;

/**
 * One scan result. {@code function} and {@code functionEntry} are null for data findings
 * outside any function. {@code key} identifies the finding across runs of the same scan.
 */
public record Finding(String ruleId, String severity, String confidence, String function,
		String functionEntry, String address, String message, JsonObject evidence) {

	/** Address order, then rule, then key: the same program always gives the same order. */
	public static final Comparator<Finding> ORDER = Comparator.comparing(Finding::address)
			.thenComparing(Finding::ruleId)
			.thenComparing(Finding::key);

	public Finding {
		evidence = evidence == null ? new JsonObject() : evidence.deepCopy();
	}

	public String key() {
		return ruleId + "@" + address + ":" + evidence.toString().hashCode();
	}

	public JsonObject toJson() {
		JsonObject out = new JsonObject();
		out.addProperty("ruleId", ruleId);
		out.addProperty("severity", severity);
		out.addProperty("confidence", confidence);
		if (function != null) {
			out.addProperty("function", function);
			out.addProperty("functionEntry", functionEntry);
		}
		out.addProperty("address", address);
		out.addProperty("message", message);
		out.add("evidence", evidence.deepCopy());
		return out;
	}

	public static Finding fromJson(JsonObject json) {
		return new Finding(json.get("ruleId").getAsString(), json.get("severity").getAsString(),
			json.get("confidence").getAsString(),
			json.has("function") ? json.get("function").getAsString() : null,
			json.has("functionEntry") ? json.get("functionEntry").getAsString() : null,
			json.get("address").getAsString(), json.get("message").getAsString(),
			json.has("evidence") ? json.getAsJsonObject("evidence") : new JsonObject());
	}
}
