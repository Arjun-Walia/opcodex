/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import com.google.gson.*;

/**
 * Saved scan results, one JSON file per scan under the project's Opcodex data folder:
 * {@code scans/<programId>/<scanId>.json}. Scan ids sort by time, so the newest is last.
 */
public final class ScanStore {

	private static final Pattern ID = Pattern.compile("[0-9a-f-]{8,64}");
	private static final int KEEP = 20;

	private final Path root;

	public ScanStore(Path opcodexDataDir) {
		this.root = opcodexDataDir.resolve("scans");
	}

	/** A saved scan: its id, the program, the rule versions used and the findings. */
	public record Saved(String scanId, String programId, long revision, String time,
			JsonObject rules, List<Finding> findings, JsonObject stats) {

		public JsonObject toJson() {
			JsonObject out = new JsonObject();
			out.addProperty("scanId", scanId);
			out.addProperty("programId", programId);
			out.addProperty("revision", revision);
			out.addProperty("time", time);
			out.add("rules", rules.deepCopy());
			out.add("stats", stats.deepCopy());
			JsonArray items = new JsonArray();
			findings.forEach(f -> items.add(f.toJson()));
			out.add("findings", items);
			return out;
		}

		static Saved fromJson(JsonObject json) {
			List<Finding> findings = new ArrayList<>();
			for (JsonElement f : json.getAsJsonArray("findings")) {
				findings.add(Finding.fromJson(f.getAsJsonObject()));
			}
			return new Saved(json.get("scanId").getAsString(), json.get("programId").getAsString(),
				json.get("revision").getAsLong(), json.get("time").getAsString(),
				json.getAsJsonObject("rules"), List.copyOf(findings), json.getAsJsonObject("stats"));
		}
	}

	public synchronized void save(Saved scan) throws IOException {
		Path dir = programDir(scan.programId());
		Files.createDirectories(dir);
		Path temp = Files.createTempFile(dir, ".scan", ".tmp");
		try {
			Files.writeString(temp, scan.toJson().toString(), StandardCharsets.UTF_8);
			Files.move(temp, file(scan.programId(), scan.scanId()),
				StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		}
		finally {
			Files.deleteIfExists(temp);
		}
		prune(dir);
	}

	/** The scan with this id, or the newest scan of the program when {@code scanId} is null. */
	public synchronized Optional<Saved> load(String programId, String scanId) throws IOException {
		String id = scanId != null ? scanId : newestId(programId).orElse(null);
		if (id == null) {
			return Optional.empty();
		}
		Path file = file(programId, id);
		if (!Files.exists(file)) {
			return Optional.empty();
		}
		try {
			return Optional.of(Saved.fromJson(
				JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()));
		}
		catch (RuntimeException e) {
			throw new IOException("The saved scan " + id + " is unreadable", e);
		}
	}

	private Optional<String> newestId(String programId) throws IOException {
		List<String> ids = ids(programDir(programId));
		return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(ids.size() - 1));
	}

	private static List<String> ids(Path dir) throws IOException {
		if (!Files.isDirectory(dir)) {
			return List.of();
		}
		try (Stream<Path> files = Files.list(dir)) {
			return files.map(p -> p.getFileName().toString())
					.filter(n -> n.endsWith(".json"))
					.map(n -> n.substring(0, n.length() - 5))
					.filter(n -> ID.matcher(n).matches())
					.sorted()
					.toList();
		}
	}

	private void prune(Path dir) throws IOException {
		List<String> ids = ids(dir);
		for (int i = 0; i < ids.size() - KEEP; i++) {
			Files.deleteIfExists(dir.resolve(ids.get(i) + ".json"));
		}
	}

	private Path programDir(String programId) {
		check(programId);
		return root.resolve(programId);
	}

	private Path file(String programId, String scanId) {
		check(scanId);
		return programDir(programId).resolve(scanId + ".json");
	}

	/** Ids come from clients; anything else could name a file outside the folder. */
	private static void check(String id) {
		if (id == null || !ID.matcher(id).matches()) {
			throw new IllegalArgumentException("Not a valid id: " + id);
		}
	}
}
