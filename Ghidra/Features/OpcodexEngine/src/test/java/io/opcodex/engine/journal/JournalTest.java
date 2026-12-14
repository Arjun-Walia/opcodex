/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.journal;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.List;

import org.junit.Test;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

public class JournalTest {

	private static JournalEntry entry(String id) {
		return new JournalEntry(id, JournalEntry.now(), "cli", "comment.set", "p1", 1, 2,
			new JsonObject(), JsonNull.INSTANCE, JsonNull.INSTANCE, null, "summary " + id);
	}

	@Test
	public void appendAfterATornLineKeepsTheNewEntry() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-journal");
		Journal journal = new Journal(dir);
		journal.append(entry("a"));
		// A crash mid-write leaves half a line without its newline.
		Files.writeString(dir.resolve(Journal.FILE_NAME), "{\"id\":\"torn\",\"time\":",
			StandardCharsets.UTF_8, StandardOpenOption.APPEND);
		journal.append(entry("b"));

		List<JournalEntry> entries = journal.newestFirst(e -> true);
		assertEquals(2, entries.size());
		assertEquals("b", entries.get(0).id());
		assertEquals("a", entries.get(1).id());
		assertEquals(1, journal.unreadableLines());
	}

	@Test
	public void linesWithWrongTypesAreSkippedNotFatal() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-journal");
		Journal journal = new Journal(dir);
		journal.append(entry("a"));
		Files.writeString(dir.resolve(Journal.FILE_NAME),
			"{\"id\":\"x\",\"time\":\"t\",\"actor\":\"cli\",\"op\":\"o\",\"programId\":\"p1\"," +
				"\"revisionBefore\":\"not-a-number\",\"revisionAfter\":2,\"target\":{}}\n" +
				"{\"id\":[1],\"time\":\"t\"}\n",
			StandardCharsets.UTF_8, StandardOpenOption.APPEND);
		journal.append(entry("c"));

		List<JournalEntry> entries = journal.newestFirst(e -> true);
		assertEquals(List.of("c", "a"), entries.stream().map(JournalEntry::id).toList());
		assertEquals(2, journal.unreadableLines());
	}
}
