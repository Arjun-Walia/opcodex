/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/** Writes scan results as a SARIF 2.1.0 log. */
public final class Sarif {

	public static final String VERSION = "2.1.0";
	public static final String SCHEMA = "https://json.schemastore.org/sarif-2.1.0.json";

	/** The binary the findings are about. */
	public record Artifact(String name, String programId, String sha256, String imageBase) {
	}

	private Sarif() {
	}

	public static JsonObject log(Artifact artifact, List<Rule> rules, List<Finding> findings,
			String toolVersion) {
		JsonObject log = new JsonObject();
		log.addProperty("$schema", SCHEMA);
		log.addProperty("version", VERSION);
		JsonObject run = new JsonObject();
		run.add("tool", tool(rules, toolVersion));
		JsonArray artifacts = new JsonArray();
		artifacts.add(artifact(artifact));
		run.add("artifacts", artifacts);
		Map<String, Integer> ruleIndex = new HashMap<>();
		for (int i = 0; i < rules.size(); i++) {
			ruleIndex.put(rules.get(i).id(), i);
		}
		JsonArray results = new JsonArray();
		for (Finding finding : findings) {
			results.add(result(artifact, finding, ruleIndex));
		}
		run.add("results", results);
		JsonArray runs = new JsonArray();
		runs.add(run);
		log.add("runs", runs);
		return log;
	}

	private static JsonObject tool(List<Rule> rules, String toolVersion) {
		JsonObject driver = new JsonObject();
		driver.addProperty("name", "Opcodex");
		driver.addProperty("semanticVersion", toolVersion);
		driver.addProperty("informationUri", "https://opcodex.xyz");
		JsonArray descriptors = new JsonArray();
		for (Rule rule : rules) {
			descriptors.add(descriptor(rule));
		}
		driver.add("rules", descriptors);
		JsonObject tool = new JsonObject();
		tool.add("driver", driver);
		return tool;
	}

	private static JsonObject descriptor(Rule rule) {
		JsonObject d = new JsonObject();
		d.addProperty("id", rule.id());
		d.addProperty("name", rule.name());
		d.add("shortDescription", message(rule.shortDescription()));
		d.add("fullDescription", message(rule.fullDescription()));
		d.add("help", message(rule.help()));
		JsonObject config = new JsonObject();
		config.addProperty("level", level(rule.severity()));
		d.add("defaultConfiguration", config);
		JsonObject properties = new JsonObject();
		properties.addProperty("ruleVersion", rule.version());
		properties.addProperty("precision", precision(rule.confidence()));
		properties.addProperty("problem.severity", severityName(rule.severity()));
		JsonArray tags = new JsonArray();
		tags.add("security");
		if (rule.cwe() != null) {
			tags.add("external/cwe/" + rule.cwe().toLowerCase(Locale.ROOT));
		}
		properties.add("tags", tags);
		d.add("properties", properties);
		return d;
	}

	private static JsonObject artifact(Artifact artifact) {
		JsonObject a = new JsonObject();
		JsonObject location = new JsonObject();
		location.addProperty("uri", artifact.name());
		a.add("location", location);
		if (artifact.sha256() != null) {
			JsonObject hashes = new JsonObject();
			hashes.addProperty("sha-256", artifact.sha256());
			a.add("hashes", hashes);
		}
		return a;
	}

	private static JsonObject result(Artifact artifact, Finding finding,
			Map<String, Integer> ruleIndex) {
		JsonObject r = new JsonObject();
		r.addProperty("ruleId", finding.ruleId());
		Integer index = ruleIndex.get(finding.ruleId());
		if (index != null) {
			r.addProperty("ruleIndex", index);
		}
		r.addProperty("level", level(finding.severity()));
		r.add("message", message(finding.message()));
		r.add("locations", locations(artifact, finding));
		JsonObject fingerprints = new JsonObject();
		fingerprints.addProperty("opcodexFinding/v1", finding.key());
		r.add("partialFingerprints", fingerprints);
		JsonObject properties = new JsonObject();
		properties.addProperty("confidence", finding.confidence());
		properties.addProperty("severity", finding.severity());
		properties.add("evidence", finding.evidence().deepCopy());
		r.add("properties", properties);
		return r;
	}

	private static JsonArray locations(Artifact artifact, Finding finding) {
		JsonObject physical = new JsonObject();
		JsonObject artifactLocation = new JsonObject();
		artifactLocation.addProperty("uri", artifact.name());
		artifactLocation.addProperty("index", 0);
		physical.add("artifactLocation", artifactLocation);
		JsonObject address = new JsonObject();
		address.addProperty("absoluteAddress", parseAddress(finding.address()));
		address.addProperty("kind", finding.function() != null ? "instruction" : "data");
		physical.add("address", address);
		JsonObject location = new JsonObject();
		location.add("physicalLocation", physical);
		if (finding.function() != null) {
			JsonArray logical = new JsonArray();
			JsonObject function = new JsonObject();
			function.addProperty("name", finding.function());
			function.addProperty("kind", "function");
			logical.add(function);
			location.add("logicalLocations", logical);
		}
		JsonArray out = new JsonArray();
		out.add(location);
		return out;
	}

	/** SARIF addresses are integers; Ghidra addresses print as hex, maybe with a space prefix. */
	static long parseAddress(String address) {
		String hex = address.contains(":") ? address.substring(address.lastIndexOf(':') + 1)
				: address;
		try {
			return Long.parseUnsignedLong(hex.replaceFirst("^0x", ""), 16);
		}
		catch (NumberFormatException e) {
			return -1;
		}
	}

	private static JsonObject message(String text) {
		JsonObject m = new JsonObject();
		m.addProperty("text", text);
		return m;
	}

	static String level(String severity) {
		return switch (severity) {
			case "high" -> "error";
			case "medium" -> "warning";
			default -> "note";
		};
	}

	private static String severityName(String severity) {
		return switch (severity) {
			case "high" -> "error";
			case "medium" -> "warning";
			default -> "recommendation";
		};
	}

	private static String precision(String confidence) {
		return switch (confidence) {
			case "high" -> "high";
			case "medium" -> "medium";
			default -> "low";
		};
	}
}
