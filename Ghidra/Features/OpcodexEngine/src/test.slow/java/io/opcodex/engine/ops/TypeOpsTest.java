/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import java.util.HashSet;
import java.util.Set;

import org.junit.*;

import com.google.gson.*;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.*;
import ghidra.program.model.listing.Program;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;

public class TypeOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private ProgramBuilder builder;
	private Program program;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "types"));
		builder = new ProgramBuilder("types", ProgramBuilder._X64, this);
		builder.createMemory(".data", "0x2000", 0x100);
		StructureDataType point = new StructureDataType(new CategoryPath("/geo"), "Point", 0);
		point.add(IntegerDataType.dataType, "x", null);
		point.add(IntegerDataType.dataType, "y", null);
		builder.addDataType(point);
		program = builder.getProgram();
		programId = engine.adopt(program);
	}

	@After
	public void tearDown() {
		engine.close();
		builder.dispose();
	}

	private JsonObject define(String path, JsonElement definition) {
		JsonObject p = params("programId", programId, "path", path, "expectedRevision",
			engine.revision(programId));
		if (definition != null) {
			p.add("definition", definition);
		}
		return engine.raw(EngineHarness.DESKTOP, null, "type.define", p);
	}

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}

	@Test
	public void listFiltersProgramTypesByNameAndKind() {
		JsonArray items = engine.client("type.list",
			params("programId", programId, "query", "point")).getAsJsonObject()
				.getAsJsonArray("items");
		assertEquals(1, items.size());
		JsonObject point = items.get(0).getAsJsonObject();
		assertEquals("/geo/Point", point.get("path").getAsString());
		assertEquals("struct", point.get("kind").getAsString());
		assertEquals(8, point.get("length").getAsInt());
		assertEquals(0, engine.client("type.list",
			params("programId", programId, "query", "point", "kind", "enum")).getAsJsonObject()
				.getAsJsonArray("items").size());
	}

	@Test
	public void listsBuiltInTypes() {
		Set<String> names = new HashSet<>();
		engine.client("type.list",
			params("programId", programId, "source", "builtin", "query", "dword", "limit", 1000))
				.getAsJsonObject().getAsJsonArray("items")
				.forEach(e -> names.add(e.getAsJsonObject().get("name").getAsString()));
		assertTrue(names.toString(), names.contains("dword"));
	}

	@Test
	public void getDescribesStructFields() {
		JsonObject point = engine.client("type.get",
			params("programId", programId, "path", "/geo/Point")).getAsJsonObject();
		assertEquals("struct", point.get("kind").getAsString());
		JsonArray fields = point.getAsJsonArray("fields");
		assertEquals(2, fields.size());
		JsonObject y = fields.get(1).getAsJsonObject();
		assertEquals("y", y.get("name").getAsString());
		assertEquals(4, y.get("offset").getAsInt());
		assertEquals("int", y.get("typeName").getAsString());
	}

	@Test
	public void defineCreatesStructWithOffsetsAndRevertRemovesIt() {
		JsonObject result = define("/net/Header", json("{\"kind\":\"struct\",\"fields\":[" +
			"{\"name\":\"magic\",\"type\":\"uint\"}," +
			"{\"name\":\"length\",\"type\":\"ushort\",\"offset\":8}," +
			"{\"name\":\"next\",\"type\":\"Header *\"}]}"));
		assertNull(result.toString(), EngineHarness.errorCode(result));
		Structure header = (Structure) program.getDataTypeManager().getDataType("/net/Header");
		assertNotNull(header);
		assertEquals(8, header.getComponentContaining(8).getOffset());
		assertEquals("length", header.getComponentContaining(8).getFieldName());
		DataTypeComponent next = header.getComponentContaining(10);
		assertEquals("next", next.getFieldName());
		assertTrue(next.getDataType() instanceof Pointer);

		engine.desktop("history.revert", params("programId", programId, "entryId",
			result.getAsJsonObject("result").get("entryId").getAsString(), "expectedRevision",
			engine.revision(programId)));
		assertNull(program.getDataTypeManager().getDataType("/net/Header"));
	}

	@Test
	public void defineEditsExistingStructAndRevertRestoresFields() {
		JsonObject result = define("/geo/Point", json("{\"kind\":\"struct\",\"packed\":true," +
			"\"fields\":[{\"name\":\"x\",\"type\":\"int\"},{\"name\":\"y\",\"type\":\"int\"}," +
			"{\"name\":\"z\",\"type\":\"int\",\"comment\":\"depth\"}]}"));
		assertNull(result.toString(), EngineHarness.errorCode(result));
		Structure point = (Structure) program.getDataTypeManager().getDataType("/geo/Point");
		assertEquals(3, point.getNumComponents());
		assertEquals("depth", point.getComponent(2).getComment());

		engine.desktop("history.revert", params("programId", programId, "entryId",
			result.getAsJsonObject("result").get("entryId").getAsString(), "expectedRevision",
			engine.revision(programId)));
		point = (Structure) program.getDataTypeManager().getDataType("/geo/Point");
		assertEquals(2, point.getNumDefinedComponents());
		assertEquals(8, point.getLength());
	}

	@Test
	public void defineCreatesEnumAndTypedef() {
		assertNull(EngineHarness.errorCode(define("/net/Proto", json("{\"kind\":\"enum\"," +
			"\"size\":2,\"values\":[{\"name\":\"TCP\",\"value\":6},{\"name\":\"UDP\"," +
			"\"value\":17}]}"))));
		ghidra.program.model.data.Enum proto =
			(ghidra.program.model.data.Enum) program.getDataTypeManager().getDataType("/net/Proto");
		assertEquals(2, proto.getLength());
		assertEquals(17, proto.getValue("UDP"));
		assertNull(EngineHarness.errorCode(
			define("/net/port_t", json("{\"kind\":\"typedef\",\"type\":\"ushort\"}"))));
		assertTrue(program.getDataTypeManager().getDataType("/net/port_t") instanceof TypeDef);
	}

	@Test
	public void deleteRemovesTypeAndRevertBringsItBack() {
		JsonObject result = define("/geo/Point", null);
		assertNull(result.toString(), EngineHarness.errorCode(result));
		assertNull(program.getDataTypeManager().getDataType("/geo/Point"));
		engine.desktop("history.revert", params("programId", programId, "entryId",
			result.getAsJsonObject("result").get("entryId").getAsString(), "expectedRevision",
			engine.revision(programId)));
		assertNotNull(program.getDataTypeManager().getDataType("/geo/Point"));
	}

	@Test
	public void badDefinitionsAreInvalidParamsAndChangeNothing() {
		long revision = engine.revision(programId);
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(define("/net/Bad",
			json("{\"kind\":\"struct\",\"fields\":[{\"name\":\"a\",\"type\":\"nope_t\"}]}"))));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(define("/net/Bad",
			json("{\"kind\":\"weird\"}"))));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(define("/net/Bad",
			json("{\"kind\":\"enum\",\"size\":3,\"values\":[]}"))));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(define("no-leading-slash",
			json("{\"kind\":\"typedef\",\"type\":\"int\"}"))));
		assertEquals(revision, engine.revision(programId));
	}

	@Test
	public void clientDefineNeedsApprovalUnderAsk() {
		JsonObject p = params("programId", programId, "path", "/net/T", "expectedRevision",
			engine.revision(programId), "definition", json("{\"kind\":\"typedef\",\"type\":\"int\"}"));
		assertEquals("APPROVAL_REQUIRED",
			EngineHarness.errorCode(engine.raw(EngineHarness.CLIENT, null, "type.define", p)));
	}
}
