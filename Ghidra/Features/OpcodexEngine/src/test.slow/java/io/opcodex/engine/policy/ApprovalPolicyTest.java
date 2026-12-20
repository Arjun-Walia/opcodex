/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.policy;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import org.junit.*;

import com.google.gson.*;

import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;
import io.opcodex.engine.catalog.*;

public class ApprovalPolicyTest extends AbstractGhidraHeadlessIntegrationTest {

	private EngineHarness engine;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		programId = engine.createProjectWithReturn42();
		engine.core().services().catalog().register(new Operation("test.run", "Runs code.",
			OperationClass.RUN, Schemas.object(), Schemas.object(), (ctx, p) -> new JsonObject()));
	}

	@After
	public void tearDown() {
		engine.close();
	}

	private JsonObject clientRename(String newName) {
		String entry = engine.core().services().workspace().openHandle(programId).orElseThrow()
				.program().getMemory().getMinAddress().toString();
		return engine.raw(EngineHarness.CLIENT, "mcp:test-client", "symbol.rename",
			params("programId", programId, "address", entry, "newName", newName,
				"expectedRevision", engine.revision(programId)));
	}

	@Test
	public void defaultPolicyIsAsk() {
		assertEquals("ask", engine.client("policy.get", new JsonObject()).getAsJsonObject()
				.get("mode")
				.getAsString());
	}

	@Test
	public void clientWriteUnderAskReturnsApprovalRequiredWithPreview() {
		JsonObject response = clientRename("parse_header");
		assertEquals("APPROVAL_REQUIRED", EngineHarness.errorCode(response));
		String preview = response.getAsJsonObject("error").getAsJsonObject("data")
				.get("preview").getAsString();
		assertTrue(preview, preview.contains("parse_header"));
	}

	@Test
	public void approvalPreviewRedactsSecretValuesAtAnyDepth() {
		JsonObject nested = params("Authorization", "Bearer nested-bearer-value", "note", "kept");
		JsonArray list = new JsonArray();
		list.add(params("PASSWORD", "list-password-value"));
		JsonObject call = params("apiKey", "sk-top-level-value", "api_key", "snake-key-value",
			"token", "token-value", "secret", "secret-value", "key", "plain-key-value",
			"keyCount", 7, "headers", nested, "accounts", list, "label", "visible-label");
		// A non-string value under a secret-looking key isn't a secret: it stays visible.
		call.add("Key", params("id", "inner-id"));
		JsonObject open = new JsonObject();
		open.addProperty("type", "object");
		engine.core().services().catalog().register(new Operation("test.anyParams",
			"Runs code with any parameters.", OperationClass.RUN, open, Schemas.object(),
			(ctx, p) -> new JsonObject()));
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "test.anyParams", call);
		assertEquals("APPROVAL_REQUIRED", EngineHarness.errorCode(response));
		String preview = response.getAsJsonObject("error").getAsJsonObject("data")
				.get("preview").getAsString();
		for (String hidden : new String[] { "sk-top-level-value", "snake-key-value",
			"token-value", "secret-value", "plain-key-value", "nested-bearer-value",
			"list-password-value" }) {
			assertFalse(preview, preview.contains(hidden));
		}
		assertTrue(preview, preview.contains("kept"));
		assertTrue(preview, preview.contains("inner-id"));
		assertTrue(preview, preview.contains("\"apiKey\""));
	}

	@Test
	public void allowWritesPermitsClientRenameButNotRun() {
		engine.desktop("policy.set", params("mode", "allow-writes"));
		JsonObject renamed = clientRename("parse_header");
		assertNull(renamed.toString(), EngineHarness.errorCode(renamed));
		JsonObject history = engine.desktop("history.list", params("programId", programId))
				.getAsJsonObject().getAsJsonArray("items").get(0).getAsJsonObject();
		assertEquals("mcp:test-client", history.get("actor").getAsString());

		JsonObject run = engine.raw(EngineHarness.CLIENT, null, "test.run", new JsonObject());
		assertEquals("APPROVAL_REQUIRED", EngineHarness.errorCode(run));

		engine.desktop("policy.set", params("mode", "allow-all"));
		assertNull(EngineHarness.errorCode(
			engine.raw(EngineHarness.CLIENT, null, "test.run", new JsonObject())));
	}

	@Test
	public void clientCannotChangePolicy() {
		JsonObject response =
			engine.raw(EngineHarness.CLIENT, null, "policy.set", params("mode", "allow-all"));
		assertEquals("FORBIDDEN", EngineHarness.errorCode(response));
	}

	@Test
	public void terminalConfirmedChangeSetsPolicyForClients() {
		String code = engine.client("policy.requestChange", params("mode", "allow-writes"))
				.getAsJsonObject().get("challenge").getAsString();
		JsonObject wrong = engine.raw(EngineHarness.CLIENT, null, "policy.confirmChange",
			params("challenge", code, "typed", code.equals("000000") ? "111111" : "000000"));
		assertEquals("FORBIDDEN", EngineHarness.errorCode(wrong));
		assertEquals("ask", engine.client("policy.get", new JsonObject()).getAsJsonObject()
				.get("mode").getAsString());

		String again = engine.client("policy.requestChange", params("mode", "allow-writes"))
				.getAsJsonObject().get("challenge").getAsString();
		engine.client("policy.confirmChange", params("challenge", again, "typed", again));
		assertEquals("allow-writes", engine.client("policy.get", new JsonObject())
				.getAsJsonObject().get("mode").getAsString());
	}

	@Test
	public void confirmIsRefusedWhenAnotherProjectWasOpenedMeanwhile() {
		String code = engine.client("policy.requestChange", params("mode", "allow-all"))
				.getAsJsonObject().get("challenge").getAsString();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "real"));
		JsonObject response = engine.raw(EngineHarness.CLIENT, null, "policy.confirmChange",
			params("challenge", code, "typed", code));
		assertEquals("FORBIDDEN", EngineHarness.errorCode(response));
		assertEquals("ask", engine.client("policy.get", new JsonObject()).getAsJsonObject()
				.get("mode").getAsString());
	}

	@Test
	public void policyPersistsWithTheProject() throws Exception {
		engine.desktop("policy.set", params("mode", "allow-writes"));
		engine.close();
		engine = new EngineHarness(engine.projectsDir());
		engine.desktop("project.open",
			params("dir", engine.projectsDir().toString(), "name", "demo"));
		assertEquals("allow-writes", engine.client("policy.get", new JsonObject())
				.getAsJsonObject().get("mode").getAsString());
	}
}
