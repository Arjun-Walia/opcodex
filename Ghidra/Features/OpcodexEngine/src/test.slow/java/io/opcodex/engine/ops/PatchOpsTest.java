/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HexFormat;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.model.listing.Instruction;
import ghidra.program.model.listing.Program;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class PatchOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		programId = engine.createProjectWithReturn42();
	}

	@After
	public void tearDown() {
		engine.close();
	}

	private Program program() {
		return engine.core().services().workspace().openHandle(programId).orElseThrow().program();
	}

	private String read(String address, int length) {
		return engine.desktop("memory.read",
			params("programId", programId, "address", address, "length", length))
				.getAsJsonObject()
				.get("hex")
				.getAsString();
	}

	private JsonObject patch(String token, String address, String hex) {
		return engine.raw(token, null, "memory.patch", params("programId", programId, "address",
			address, "hex", hex, "expectedRevision", engine.revision(programId)));
	}

	private JsonArray history() {
		return engine.desktop("history.list", params("programId", programId)).getAsJsonObject()
				.getAsJsonArray("items");
	}

	@Test
	public void patchWritesBytesAndIsJournaledAndRevertible() {
		JsonObject result = patch(EngineHarness.DESKTOP, "0x5", "07").getAsJsonObject("result");
		assertNotNull(result);
		assertEquals("b807000000", read("0x4", 5));
		JsonObject entry = history().get(0).getAsJsonObject();
		assertEquals("memory.patch", entry.get("op").getAsString());
		assertEquals(result.get("entryId").getAsString(), entry.get("id").getAsString());
		assertTrue(entry.get("revertible").getAsBoolean());

		engine.desktop("history.revert", params("programId", programId, "entryId",
			entry.get("id").getAsString(), "expectedRevision", engine.revision(programId)));
		assertEquals("b82a000000", read("0x4", 5));
	}

	@Test
	public void revertRefusesWhenBytesChangedAgain() {
		String first = patch(EngineHarness.DESKTOP, "0x5", "07").getAsJsonObject("result")
				.get("entryId").getAsString();
		patch(EngineHarness.DESKTOP, "0x5", "09");
		JsonObject response = engine.raw(EngineHarness.DESKTOP, null, "history.revert",
			params("programId", programId, "entryId", first, "expectedRevision",
				engine.revision(programId)));
		assertEquals("CONFLICT", EngineHarness.errorCode(response));
		assertEquals("09", read("0x5", 1));
	}

	@Test
	public void patchOutsideMemoryIsInvalidAndChangesNothing() {
		long revision = engine.revision(programId);
		int entries = history().size();
		JsonObject response = patch(EngineHarness.DESKTOP, "0xa", "c3c3c3");
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
		assertEquals(revision, engine.revision(programId));
		assertEquals("nothing is journaled", entries, history().size());
	}

	@Test
	public void malformedHexIsInvalidParams() {
		assertEquals("INVALID_PARAMS",
			EngineHarness.errorCode(patch(EngineHarness.DESKTOP, "0x5", "0g")));
	}

	@Test
	public void clientPatchNeedsApprovalUnderAsk() {
		JsonObject response = patch(EngineHarness.CLIENT, "0x5", "07");
		assertEquals("APPROVAL_REQUIRED", EngineHarness.errorCode(response));
		assertEquals("2a", read("0x5", 1));
	}

	@Test
	public void assembleReplacesAnInstructionAndRedisassembles() throws Exception {
		engine.desktop("code.define", params("programId", programId, "address", "0x0",
			"expectedRevision", engine.revision(programId)));
		JsonObject result = engine.desktop("instruction.assemble",
			params("programId", programId, "address", "0x4", "instruction", "MOV EAX,0x7",
				"expectedRevision", engine.revision(programId)))
				.getAsJsonObject();
		assertEquals("b807000000", result.get("bytes").getAsString());
		assertEquals("b807000000", read("0x4", 5));
		Instruction ins = program().getListing().getInstructionAt(
			program().getAddressFactory().getAddress("0x4"));
		assertNotNull("the patched instruction is code again", ins);
		assertEquals("MOV EAX,0x7", ins.toString());
		assertEquals("instruction.assemble", history().get(0).getAsJsonObject().get("op")
				.getAsString());
	}

	@Test
	public void assembleRejectsNonsense() {
		JsonObject response = engine.raw(EngineHarness.DESKTOP, null, "instruction.assemble",
			params("programId", programId, "address", "0x4", "instruction", "FLY TO THE MOON",
				"expectedRevision", engine.revision(programId)));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}

	@Test
	public void exportBinaryWritesPatchedFileAndRefusesOverwrite() throws Exception {
		patch(EngineHarness.DESKTOP, "0x5", "07");
		Path out = engine.projectsDir().resolve("patched.bin");
		JsonObject result = engine.desktop("program.exportBinary",
			params("programId", programId, "path", out.toString())).getAsJsonObject();
		assertEquals(EngineHarness.RETURN_42.length, result.get("bytes").getAsInt());
		byte[] expected = EngineHarness.RETURN_42.clone();
		expected[5] = 0x07;
		assertEquals(HexFormat.of().formatHex(expected),
			HexFormat.of().formatHex(Files.readAllBytes(out)));

		JsonObject again = engine.raw(EngineHarness.DESKTOP, null, "program.exportBinary",
			params("programId", programId, "path", out.toString()));
		assertEquals("CONFLICT", EngineHarness.errorCode(again));
		engine.desktop("program.exportBinary",
			params("programId", programId, "path", out.toString(), "overwrite", true));
	}

	@Test
	public void exportBinaryWritesOutsideTheProjectSoClientsNeedRunApproval() throws Exception {
		Path out = engine.projectsDir().resolve("agent.bin");
		JsonObject exportParams = params("programId", programId, "path", out.toString());
		engine.desktop("policy.set", params("mode", "allow-writes"));
		JsonObject refused = engine.raw(EngineHarness.CLIENT, null, "program.exportBinary",
			exportParams);
		assertEquals("APPROVAL_REQUIRED", EngineHarness.errorCode(refused));
		assertFalse(Files.exists(out));

		engine.desktop("policy.set", params("mode", "allow-all"));
		JsonObject allowed = engine.raw(EngineHarness.CLIENT, null, "program.exportBinary",
			exportParams);
		assertNull(allowed.toString(), EngineHarness.errorCode(allowed));
		assertTrue(Files.exists(out));
	}

	@Test
	public void exportBinaryRefusesNetworkPathsFromClients() {
		engine.desktop("policy.set", params("mode", "allow-all"));
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "program.exportBinary",
			params("programId", programId, "path", "\\\\server\\share\\x.bin"));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(response));
	}
}
