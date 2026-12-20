/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.*;
import ghidra.program.model.listing.*;
import ghidra.program.model.symbol.SourceType;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class VariableOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private ProgramBuilder builder;
	private Program program;
	private String programId;
	private Function function;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "vars"));
		builder = new ProgramBuilder("vars", ProgramBuilder._X64, this);
		builder.createMemory(".text", "0x1000", 0x100);
		builder.createMemory(".data", "0x2000", 0x100);
		function = builder.createEmptyFunction("handle", "0x1000", 16, IntegerDataType.dataType,
			new ParameterImpl("buf", new PointerDataType(), builder.getProgram()),
			new ParameterImpl("len", IntegerDataType.dataType, builder.getProgram()));
		int tx = builder.getProgram().startTransaction("local");
		function.addLocalVariable(new LocalVariableImpl("count", IntegerDataType.dataType, -0x10,
			builder.getProgram()), SourceType.USER_DEFINED);
		builder.getProgram().endTransaction(tx, true);
		program = builder.getProgram();
		programId = engine.adopt(program);
	}

	@After
	public void tearDown() {
		engine.close();
		builder.dispose();
	}

	private JsonObject call(String op, Object... kv) {
		JsonObject p = params(kv);
		p.addProperty("programId", programId);
		p.addProperty("expectedRevision", engine.revision(programId));
		return engine.raw(EngineHarness.DESKTOP, null, op, p);
	}

	private String revert(JsonObject response) {
		JsonObject reverted = engine.raw(EngineHarness.DESKTOP, null, "history.revert",
			params("programId", programId, "entryId",
				response.getAsJsonObject("result").get("entryId").getAsString(),
				"expectedRevision", engine.revision(programId)));
		return EngineHarness.errorCode(reverted);
	}

	@Test
	public void retypesParameterAndReverts() {
		JsonObject response = call("variable.retype", "function", "0x1000", "variable", "len",
			"type", "uint");
		assertNull(response.toString(), EngineHarness.errorCode(response));
		assertEquals("uint", function.getParameter(1).getDataType().getName());
		assertNull(revert(response));
		assertEquals("int", function.getParameter(1).getDataType().getName());
	}

	@Test
	public void retypesLocalToPointer() {
		JsonObject response = call("variable.retype", "function", "0x1000", "variable", "count",
			"type", "char *");
		assertNull(response.toString(), EngineHarness.errorCode(response));
		Variable count = null;
		for (Variable v : function.getLocalVariables()) {
			if (v.getName().equals("count")) {
				count = v;
			}
		}
		assertNotNull(count);
		assertEquals("char *", count.getDataType().getName());
	}

	@Test
	public void retypesGlobalByAddress() {
		JsonObject response = call("variable.retype", "address", "0x2000", "type", "dword");
		assertNull(response.toString(), EngineHarness.errorCode(response));
		assertEquals("dword", program.getListing().getDataAt(builder.addr("0x2000"))
				.getDataType().getName());
		response = call("variable.retype", "address", "0x2000", "type", "word");
		assertEquals("word", program.getListing().getDataAt(builder.addr("0x2000"))
				.getDataType().getName());
		assertNull(revert(response));
		assertEquals("dword", program.getListing().getDataAt(builder.addr("0x2000"))
				.getDataType().getName());
	}

	@Test
	public void unknownVariableIsNotFound() {
		assertEquals("NOT_FOUND", EngineHarness.errorCode(
			call("variable.retype", "function", "0x1000", "variable", "nope", "type", "int")));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(
			call("variable.retype", "type", "int")));
	}

	@Test
	public void setSignatureParsesPrototypeAndReverts() {
		JsonObject response = call("function.setSignature", "function", "0x1000", "prototype",
			"long handle_packet(char * data, unsigned int size, int flags)");
		assertNull(response.toString(), EngineHarness.errorCode(response));
		assertEquals("handle_packet", function.getName());
		assertEquals(3, function.getParameterCount());
		assertEquals("size", function.getParameter(1).getName());
		assertEquals("long", function.getReturnType().getName());

		assertNull(revert(response));
		assertEquals("handle", function.getName());
		assertEquals(2, function.getParameterCount());
		assertEquals("len", function.getParameter(1).getName());
		assertEquals("int", function.getReturnType().getName());
	}

	@Test
	public void setSignatureCanChangeCallingConvention() {
		String[] names = program.getCompilerSpec().getCallingConventions().length > 0
				? new String[] { program.getCompilerSpec().getCallingConventions()[0].getName() }
				: new String[0];
		assumeTrue(names.length > 0);
		JsonObject response = call("function.setSignature", "function", "0x1000", "prototype",
			"int handle(void * buf, int len)", "callingConvention", names[0]);
		assertNull(response.toString(), EngineHarness.errorCode(response));
		assertEquals(names[0], function.getCallingConventionName());
	}

	@Test
	public void badPrototypeOrConventionIsInvalidParams() {
		long revision = engine.revision(programId);
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(call("function.setSignature",
			"function", "0x1000", "prototype", "int handle(nope_t x)")));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(call("function.setSignature",
			"function", "0x1000", "prototype", "this is not C")));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(call("function.setSignature",
			"function", "0x1000", "prototype", "int handle(void)", "callingConvention",
			"__martian")));
		assertEquals(revision, engine.revision(programId));
	}

	private static void assumeTrue(boolean condition) {
		org.junit.Assume.assumeTrue(condition);
	}
}
