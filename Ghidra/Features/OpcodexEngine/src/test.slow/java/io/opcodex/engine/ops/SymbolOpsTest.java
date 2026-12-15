/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.VoidDataType;
import ghidra.program.model.listing.Program;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class SymbolOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private ProgramBuilder builder;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "symbols"));
		builder = new ProgramBuilder("symbols", ProgramBuilder._X64, this);
		builder.createMemory(".text", "0x1000", 0x200);
		builder.createEmptyFunction("parse_header", "0x1000", 16, VoidDataType.dataType);
		builder.createEmptyFunction("main", "0x1100", 16, VoidDataType.dataType);
		builder.createLabel("0x1020", "magic_table");
		builder.createNamespace("crypto");
		builder.createLabel("0x1030", "sbox", "crypto");
		builder.createEntryPoint("0x1100", "main");
		builder.createExternalLibraries("KERNEL32.DLL");
		builder.createExternalReference("0x1004", "KERNEL32.DLL", "CreateFileW", 0);
		builder.createExternalReference("0x1008", "KERNEL32.DLL", "VirtualAlloc", 0);
		Program program = builder.getProgram();
		programId = engine.adopt(program);
	}

	@After
	public void tearDown() {
		engine.close();
		builder.dispose();
	}

	private JsonObject list(Object... extra) {
		JsonObject p = params(extra);
		p.addProperty("programId", programId);
		return engine.client("symbol.list", p).getAsJsonObject();
	}

	private static Set<String> names(JsonObject page) {
		Set<String> out = new HashSet<>();
		page.getAsJsonArray("items").forEach(e -> out.add(e.getAsJsonObject().get("name").getAsString()));
		return out;
	}

	@Test
	public void listsSymbolsWithTypeNamespaceAndSource() {
		JsonObject page = list();
		Set<String> names = names(page);
		assertTrue(names.containsAll(Set.of("parse_header", "main", "magic_table", "sbox")));
		JsonObject sbox = null;
		for (JsonElement e : page.getAsJsonArray("items")) {
			if (e.getAsJsonObject().get("name").getAsString().equals("sbox")) {
				sbox = e.getAsJsonObject();
			}
		}
		assertNotNull(sbox);
		assertEquals("label", sbox.get("type").getAsString());
		assertEquals("crypto", sbox.get("namespace").getAsString());
		assertEquals("crypto::sbox", sbox.get("fullName").getAsString());
		assertEquals("00001030", sbox.get("address").getAsString());
		assertEquals("user", sbox.get("source").getAsString());
	}

	@Test
	public void filtersByNameTypeNamespaceAndSource() {
		assertEquals(Set.of("parse_header"), names(list("name", "PARSE")));
		Set<String> functions = names(list("type", "function"));
		assertTrue(functions.containsAll(Set.of("parse_header", "main")));
		assertFalse(functions.contains("magic_table"));
		assertEquals(Set.of("sbox"), names(list("namespace", "crypto", "type", "label")));
		assertTrue(names(list("source", "imported")).contains("CreateFileW"));
		assertFalse(names(list("source", "imported")).contains("parse_header"));
	}

	@Test
	public void pagesWithCursorWithoutRepeats() {
		Set<String> seen = new HashSet<>();
		String cursor = null;
		int pages = 0;
		do {
			JsonObject page = cursor == null ? list("limit", 2) : list("limit", 2, "cursor", cursor);
			for (String name : names(page)) {
				assertTrue("repeated " + name, seen.add(name));
			}
			cursor = page.has("nextCursor") ? page.get("nextCursor").getAsString() : null;
			pages++;
		}
		while (cursor != null && pages < 50);
		assertTrue(pages > 2);
		assertTrue(seen.containsAll(Set.of("parse_header", "main", "magic_table", "sbox")));
	}

	@Test
	public void importsListLibraryAndReferences() {
		JsonArray items = engine.client("program.imports", params("programId", programId))
				.getAsJsonObject()
				.getAsJsonArray("items");
		Set<String> names = new HashSet<>();
		for (JsonElement e : items) {
			JsonObject item = e.getAsJsonObject();
			assertEquals("KERNEL32.DLL", item.get("library").getAsString());
			names.add(item.get("name").getAsString());
			if (item.get("name").getAsString().equals("CreateFileW")) {
				assertEquals(1, item.get("references").getAsInt());
			}
		}
		assertEquals(Set.of("CreateFileW", "VirtualAlloc"), names);
	}

	@Test
	public void exportsListEntryPoints() {
		JsonArray items = engine.client("program.exports", params("programId", programId))
				.getAsJsonObject()
				.getAsJsonArray("items");
		assertEquals(1, items.size());
		JsonObject main = items.get(0).getAsJsonObject();
		assertEquals("main", main.get("name").getAsString());
		assertEquals("00001100", main.get("address").getAsString());
		assertTrue(main.get("function").getAsBoolean());
	}

	@Test
	public void unknownTypeFilterIsInvalidParams() {
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "symbol.list",
			params("programId", programId, "type", "planet"));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}
}
