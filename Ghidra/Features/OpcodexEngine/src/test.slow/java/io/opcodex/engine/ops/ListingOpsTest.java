/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.address.Address;
import ghidra.program.model.listing.*;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class ListingOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private ProgramBuilder builder;
	private Program program;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "listing"));
		builder = new ProgramBuilder("listing", ProgramBuilder._X64, this);
		builder.createMemory(".text", "0x1000", 0x100);
		// push rbp; mov rbp,rsp; mov eax,42; pop rbp; ret
		builder.setBytes("0x1000", "55 48 89 e5 b8 2a 00 00 00 5d c3");
		builder.setBytes("0x1080", "78 56 34 12 00 00 00 00");
		program = builder.getProgram();
		programId = engine.adopt(program);
	}

	@After
	public void tearDown() {
		engine.close();
		builder.dispose();
	}

	private Address addr(String text) {
		return builder.addr(text);
	}

	private JsonObject write(String op, Object... kv) {
		JsonObject p = params(kv);
		p.addProperty("programId", programId);
		p.addProperty("expectedRevision", engine.revision(programId));
		return engine.desktop(op, p).getAsJsonObject();
	}

	private void revert(String entryId) {
		engine.desktop("history.revert", params("programId", programId, "entryId", entryId,
			"expectedRevision", engine.revision(programId)));
	}

	@Test
	public void codeDefineDisassemblesFollowingFlowAndReverts() {
		JsonObject result = write("code.define", "address", "0x1000");
		assertEquals(5, result.get("instructions").getAsInt());
		assertNotNull(program.getListing().getInstructionAt(addr("0x100a")));
		revert(result.get("entryId").getAsString());
		assertNull(program.getListing().getInstructionAt(addr("0x1000")));
		assertNull(program.getListing().getInstructionAt(addr("0x100a")));
	}

	@Test
	public void codeDefineJournalsOnlyWhatItDisassembledAndRevertLeavesTheGapAlone()
			throws Exception {
		// jmp 0x10a0 at 0x1020, ret at 0x10a0; a dword at 0x1080 sits between them.
		builder.setBytes("0x1020", "e9 7b 00 00 00");
		builder.setBytes("0x10a0", "c3");
		write("data.define", "address", "0x1080", "type", "dword");
		JsonObject result = write("code.define", "address", "0x1020");
		assertEquals(2, result.get("instructions").getAsInt());
		String entryId = result.get("entryId").getAsString();
		var entry = engine.core().services().journal().find(entryId).orElseThrow();
		assertEquals(entry.after().toString(), 2, entry.after().getAsJsonArray().size());
		assertEquals(entry.before().toString(), 0, entry.before().getAsJsonArray().size());

		// A later edit in the gap isn't part of code.define, so reverting it is no conflict.
		write("data.define", "address", "0x1040", "type", "dword");
		revert(entryId);
		assertNull(program.getListing().getInstructionAt(addr("0x1020")));
		assertNull(program.getListing().getInstructionAt(addr("0x10a0")));
		assertTrue(program.getListing().getDataAt(addr("0x1040")).isDefined());
		assertTrue(program.getListing().getDataAt(addr("0x1080")).isDefined());
	}

	@Test
	public void codeDefineOnDataIsConflict() {
		write("data.define", "address", "0x1000", "type", "dword");
		JsonObject response = engine.raw(EngineHarness.DESKTOP, null, "code.define",
			params("programId", programId, "address", "0x1000", "expectedRevision",
				engine.revision(programId)));
		assertEquals("CONFLICT", EngineHarness.errorCode(response));
	}

	@Test
	public void dataDefineAppliesTypeAndReverts() {
		JsonObject result = write("data.define", "address", "0x1080", "type", "dword");
		Data data = program.getListing().getDataAt(addr("0x1080"));
		assertEquals("dword", data.getDataType().getName());
		assertEquals(0x12345678L, data.getScalar(0).getValue());
		revert(result.get("entryId").getAsString());
		assertFalse(program.getListing().getDataAt(addr("0x1080")).isDefined());
	}

	@Test
	public void dataDefineOverExistingDataNeedsReplace() {
		write("data.define", "address", "0x1080", "type", "dword");
		JsonObject response = engine.raw(EngineHarness.DESKTOP, null, "data.define",
			params("programId", programId, "address", "0x1080", "type", "qword",
				"expectedRevision", engine.revision(programId)));
		assertEquals("CONFLICT", EngineHarness.errorCode(response));
		JsonObject replaced = write("data.define", "address", "0x1080", "type", "qword",
			"replace", true);
		assertEquals("qword", program.getListing().getDataAt(addr("0x1080")).getDataType()
				.getName());
		revert(replaced.get("entryId").getAsString());
		assertEquals("dword", program.getListing().getDataAt(addr("0x1080")).getDataType()
				.getName());
	}

	@Test
	public void unknownTypeIsInvalidParams() {
		JsonObject response = engine.raw(EngineHarness.DESKTOP, null, "data.define",
			params("programId", programId, "address", "0x1080", "type", "no_such_type_t",
				"expectedRevision", engine.revision(programId)));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}

	@Test
	public void listingClearRemovesCodeAndRevertRestoresIt() {
		write("code.define", "address", "0x1000");
		JsonObject cleared = write("listing.clear", "address", "0x1000", "end", "0x100a");
		assertNull(program.getListing().getInstructionAt(addr("0x1000")));
		assertEquals(5, cleared.get("cleared").getAsInt());
		revert(cleared.get("entryId").getAsString());
		Instruction ins = program.getListing().getInstructionAt(addr("0x1004"));
		assertNotNull(ins);
		assertEquals("MOV EAX,0x2a", ins.toString());
		assertNotNull(program.getListing().getInstructionAt(addr("0x100a")));
	}

	@Test
	public void listingClearOfOneUnitDefaultsToThatUnit() {
		write("data.define", "address", "0x1080", "type", "qword");
		JsonObject cleared = write("listing.clear", "address", "0x1084");
		assertEquals(1, cleared.get("cleared").getAsInt());
		assertFalse(program.getListing().getDataAt(addr("0x1080")).isDefined());
	}
}
