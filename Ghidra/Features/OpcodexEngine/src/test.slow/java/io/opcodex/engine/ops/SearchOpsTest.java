/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.VoidDataType;
import ghidra.program.model.listing.CommentType;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class SearchOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private ProgramBuilder builder;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "search"));
		builder = new ProgramBuilder("search", ProgramBuilder._X64, this);
		builder.createMemory(".text", "0x1000", 0x100);
		builder.createMemory(".data", "0x2000", 0x100);
		// mov rax,[rsp+0x8]; mov rcx,[rsp+0x10]; xor eax,eax; ret
		builder.setBytes("0x1000", "48 8b 44 24 08 48 8b 4c 24 10 31 c0 c3", true);
		builder.createEmptyFunction("check_license", "0x1000", 13, VoidDataType.dataType);
		builder.createString("0x2000", "Secret Key Here", java.nio.charset.StandardCharsets.US_ASCII,
			true, ghidra.program.model.data.StringDataType.dataType);
		builder.setBytes("0x2040", "53 00 65 00 63 00 72 00 65 00 74 00");
		builder.createComment("0x1005", "loads the secret length", CommentType.EOL);
		programId = engine.adopt(builder.getProgram());
	}

	@After
	public void tearDown() {
		engine.close();
		builder.dispose();
	}

	private JsonObject call(String op, Object... kv) {
		JsonObject p = params(kv);
		p.addProperty("programId", programId);
		return engine.client(op, p).getAsJsonObject();
	}

	private static List<String> addresses(JsonObject page) {
		List<String> out = new ArrayList<>();
		page.getAsJsonArray("items")
				.forEach(e -> out.add(e.getAsJsonObject().get("address").getAsString()));
		return out;
	}

	@Test
	public void bytePatternWithWildcardsFindsBothLoads() {
		JsonObject page = call("search.bytes", "pattern", "48 8b ?? 24");
		assertEquals(List.of("00001000", "00001005"), addresses(page));
		JsonObject first = page.getAsJsonArray("items").get(0).getAsJsonObject();
		assertEquals("488b4424", first.get("bytes").getAsString());
		assertEquals("check_license", first.get("function").getAsString());
		assertFalse(page.has("nextCursor"));
	}

	@Test
	public void bytePatternPagesWithCursor() {
		JsonObject page = call("search.bytes", "pattern", "48 8b ?? 24", "limit", 1);
		assertEquals(List.of("00001000"), addresses(page));
		String cursor = page.get("nextCursor").getAsString();
		JsonObject next = call("search.bytes", "pattern", "48 8b ?? 24", "limit", 1, "cursor",
			cursor);
		assertEquals(List.of("00001005"), addresses(next));
	}

	@Test
	public void malformedBytePatternIsInvalidParams() {
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "search.bytes",
			params("programId", programId, "pattern", "48 zz"));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}

	@Test
	public void textSearchInMemoryFindsAsciiAndUtf16() {
		assertEquals(List.of("00002000"),
			addresses(call("search.text", "query", "secret", "in", "memory")));
		assertEquals(List.of("00002040"), addresses(
			call("search.text", "query", "Secret", "in", "memory", "encoding", "utf16le")));
		assertEquals(List.of(), addresses(
			call("search.text", "query", "secret", "in", "memory", "caseSensitive", true)));
	}

	@Test
	public void textSearchInNamesCommentsAndStrings() {
		JsonObject names = call("search.text", "query", "LICENSE", "in", "names");
		assertEquals(List.of("00001000"), addresses(names));
		assertEquals("check_license",
			names.getAsJsonArray("items").get(0).getAsJsonObject().get("text").getAsString());
		JsonObject comments = call("search.text", "query", "secret", "in", "comments");
		assertEquals(List.of("00001005"), addresses(comments));
		assertEquals("check_license", comments.getAsJsonArray("items").get(0).getAsJsonObject()
				.get("function").getAsString());
		assertEquals(List.of("00002000"),
			addresses(call("search.text", "query", "key", "in", "strings")));
	}

	@Test
	public void instructionSearchByMnemonicAndOperands() {
		assertEquals(List.of("00001000", "00001005"),
			addresses(call("search.instructions", "mnemonic", "MOV", "operands", "*RSP*")));
		assertEquals(List.of("00001005"),
			addresses(call("search.instructions", "mnemonic", "mov", "operands", "rcx,*")));
		JsonObject regex = call("search.instructions", "regex", "^XOR EAX,EAX$");
		assertEquals(List.of("0000100a"), addresses(regex));
		assertEquals("XOR EAX,EAX",
			regex.getAsJsonArray("items").get(0).getAsJsonObject().get("text").getAsString());
	}

	@Test
	public void instructionSearchNeedsACriterion() {
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "search.instructions",
			params("programId", programId));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}
}
