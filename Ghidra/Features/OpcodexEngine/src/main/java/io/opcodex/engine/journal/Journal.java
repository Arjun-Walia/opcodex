/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.journal;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;

import com.google.gson.JsonParser;

import ghidra.util.Msg;

/** Append-only record of every change, stored as one JSON object per line. */
public final class Journal {

	public static final String FILE_NAME = "journal.jsonl";

	private final Path file;
	private int unreadableLines;

	public Journal(Path dataDir) {
		this.file = dataDir.resolve(FILE_NAME);
	}

	/**
	 * Appends one whole line and forces it to disk before returning. If an earlier write was
	 * torn by a crash (the file doesn't end in a newline), the torn line is closed first so the
	 * new entry never merges with it.
	 */
	public synchronized void append(JournalEntry entry) throws IOException {
		Files.createDirectories(file.getParent());
		String json = entry.toJson().toString() + "\n";
		if (endsTorn()) {
			Msg.warn(this, "Closing a torn journal line in " + file);
			json = "\n" + json;
		}
		byte[] line = json.getBytes(StandardCharsets.UTF_8);
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE,
			StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
			ByteBuffer buffer = ByteBuffer.wrap(line);
			while (buffer.hasRemaining()) {
				channel.write(buffer);
			}
			channel.force(true);
		}
	}

	private boolean endsTorn() throws IOException {
		if (!Files.exists(file)) {
			return false;
		}
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ)) {
			long size = channel.size();
			if (size == 0) {
				return false;
			}
			ByteBuffer last = ByteBuffer.allocate(1);
			channel.read(last, size - 1);
			return last.get(0) != '\n';
		}
	}

	/** Lines skipped as unreadable (torn or malformed) by the last read. */
	public synchronized int unreadableLines() {
		return unreadableLines;
	}

	/** Entries matching the filter, newest first. Unreadable lines are skipped and counted. */
	public synchronized List<JournalEntry> newestFirst(Predicate<JournalEntry> filter)
			throws IOException {
		List<JournalEntry> out = new ArrayList<>();
		unreadableLines = 0;
		if (!Files.exists(file)) {
			return out;
		}
		for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
			if (line.isBlank()) {
				continue;
			}
			try {
				JournalEntry entry = JournalEntry.fromJson(JsonParser.parseString(line).getAsJsonObject());
				if (filter.test(entry)) {
					out.add(entry);
				}
			}
			catch (RuntimeException e) {
				// A torn line after a crash, or one with wrong types; keep every complete entry.
				unreadableLines++;
				Msg.warn(this, "Skipping an unreadable journal line in " + file);
			}
		}
		Collections.reverse(out);
		return out;
	}

	/** The highest revision journaled for a program, or 0 if none. */
	public long maxRevision(String programId) throws IOException {
		return newestFirst(e -> e.programId().equals(programId)).stream()
				.mapToLong(e -> Math.max(e.revisionBefore(), e.revisionAfter()))
				.max()
				.orElse(0);
	}

	public Optional<JournalEntry> find(String id) throws IOException {
		return newestFirst(e -> e.id().equals(id)).stream().findFirst();
	}
}
