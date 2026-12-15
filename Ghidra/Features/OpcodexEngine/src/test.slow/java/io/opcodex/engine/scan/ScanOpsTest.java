/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import static io.opcodex.engine.EngineHarness.params;
import static org.junit.Assert.*;

import java.nio.file.*;
import java.util.concurrent.TimeUnit;

import org.junit.*;

import com.google.gson.*;

import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.EngineHarness;
import io.opcodex.engine.workspace.ProgramHandle;
import io.opcodex.engine.workspace.Workspace;

/** scan.run, scan.results and scan.sarif through the engine, as the CLI and MCP use them. */
public class ScanOpsTest extends AbstractGhidraHeadlessIntegrationTest {

	private static final int BUILT_IN_RULES = 7;
	private static final java.util.Set<String> LEVELS = java.util.Set.of("error", "warning", "note");

	private EngineHarness engine;
	private ScanPrograms programs;
	private String programId;

	@Before
	public void setUp() throws Exception {
		engine = new EngineHarness();
		engine.desktop("project.create",
			params("dir", engine.projectsDir().toString(), "name", "scans"));
		programs = new ScanPrograms("vulnerable", this);
		programs.dangerousCalls();
		programs.copies();
		programs.secrets();
		programId = engine.adopt(programs.builder().getProgram());
	}

	@After
	public void tearDown() {
		engine.close();
		programs.builder().dispose();
	}

	@Test
	public void scanSavesFindingsPagesThemAndRecordsTheRunInHistory() {
		JsonObject run = engine.client("scan.run", params("programId", programId)).getAsJsonObject();
		int total = run.get("findingCount").getAsInt();
		assertTrue(run.toString(), total >= 7);
		String scanId = run.get("scanId").getAsString();

		JsonObject page1 = engine.client("scan.results",
			params("programId", programId, "limit", 2)).getAsJsonObject();
		assertEquals(scanId, page1.get("scanId").getAsString());
		assertEquals(2, page1.getAsJsonArray("items").size());
		JsonObject page2 = engine.client("scan.results", params("programId", programId, "limit",
			1000, "cursor", page1.get("nextCursor").getAsString())).getAsJsonObject();
		assertEquals(total - 2, page2.getAsJsonArray("items").size());

		JsonObject high = engine.client("scan.results",
			params("programId", programId, "severity", "high")).getAsJsonObject();
		for (JsonElement f : high.getAsJsonArray("items")) {
			assertEquals("high", f.getAsJsonObject().get("severity").getAsString());
		}
		JsonObject first = page1.getAsJsonArray("items").get(0).getAsJsonObject();
		for (String field : new String[] { "ruleId", "severity", "confidence", "address",
			"message", "evidence" }) {
			assertTrue(field, first.has(field));
		}

		JsonObject newest = engine.client("history.list", params("programId", programId))
				.getAsJsonObject().getAsJsonArray("items").get(0).getAsJsonObject();
		assertEquals("scan.run", newest.get("op").getAsString());
		assertEquals(scanId, newest.getAsJsonObject("target").get("scanId").getAsString());
	}

	@Test
	public void sarifIsAValid210LogWithRulesAndLocations() {
		engine.client("scan.run", params("programId", programId));
		JsonObject sarif = engine.client("scan.sarif", params("programId", programId))
				.getAsJsonObject();
		assertEquals("2.1.0", sarif.get("version").getAsString());
		assertTrue(sarif.get("$schema").getAsString().contains("sarif-2.1.0"));
		JsonObject run = sarif.getAsJsonArray("runs").get(0).getAsJsonObject();
		JsonArray rules = run.getAsJsonObject("tool").getAsJsonObject("driver").getAsJsonArray("rules");
		assertEquals(BUILT_IN_RULES, rules.size());
		JsonArray results = run.getAsJsonArray("results");
		assertTrue(results.size() > 0);
		for (JsonElement element : results) {
			JsonObject result = element.getAsJsonObject();
			int index = result.get("ruleIndex").getAsInt();
			assertEquals(result.get("ruleId"), rules.get(index).getAsJsonObject().get("id"));
			assertTrue(LEVELS.contains(result.get("level").getAsString()));
			JsonObject location = result.getAsJsonArray("locations").get(0).getAsJsonObject()
					.getAsJsonObject("physicalLocation");
			assertTrue(location.getAsJsonObject("address").get("absoluteAddress").getAsLong() > 0);
			assertTrue(result.getAsJsonObject("partialFingerprints").has("opcodexFinding/v1"));
		}
	}

	@Test
	public void scanCanBeLimitedToFunctionsAndRules() {
		String entry = engine.client("program.functions.list", params("programId", programId))
				.getAsJsonObject().getAsJsonArray("items").get(0).getAsJsonObject()
				.get("entry").getAsString();
		JsonArray functions = new JsonArray();
		functions.add(entry);
		JsonArray rules = new JsonArray();
		rules.add("OPX004");
		JsonObject run = engine.client("scan.run", params("programId", programId, "functions",
			functions, "rules", rules)).getAsJsonObject();
		assertEquals("functions", run.get("scope").getAsString());
		JsonObject results = engine.client("scan.results", params("programId", programId))
				.getAsJsonObject();
		for (JsonElement f : results.getAsJsonArray("items")) {
			assertEquals("OPX004", f.getAsJsonObject().get("ruleId").getAsString());
		}
		JsonArray unknown = new JsonArray();
		unknown.add("NOPE");
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(engine.raw(EngineHarness.CLIENT,
			null, "scan.run", params("programId", programId, "rules", unknown))));
		assertEquals("INVALID_PARAMS", EngineHarness.errorCode(engine.raw(EngineHarness.CLIENT,
			null, "scan.results", params("programId", programId, "scanId", "../../x"))));
	}

	@Test
	public void backgroundScanIsAJobWithProgress() throws Exception {
		JsonObject started = engine.desktop("scan.run",
			params("programId", programId, "background", true)).getAsJsonObject();
		String jobId = started.get("jobId").getAsString();
		JsonObject job = waitForJob(jobId);
		assertEquals(job.toString(), "done", job.get("state").getAsString());
		assertTrue(job.getAsJsonObject("result").has("scanId"));
	}

	@Test
	public void foregroundScanDoesNotHoldTheWorkspaceLock() throws Exception {
		Workspace workspace = engine.core().services().workspace();
		ProgramHandle handle = workspace.get(programId);
		Thread scan;
		// The scan needs the handle's monitor to get its decompiler pool, so holding it parks the
		// scan part-way through.
		synchronized (handle) {
			scan = new Thread(() -> engine.client("scan.run", params("programId", programId)),
				"test-scan");
			scan.start();
			waitUntilBlocked(scan);
			assertTrue("Another client can use the workspace while a scan runs",
				lockWithin(workspace, 10));
		}
		scan.join(TimeUnit.SECONDS.toMillis(120));
		assertFalse(scan.isAlive());
	}

	@Test
	public void scanRecordsTheRevisionItFinishedAtAndFlagsAChangeDuringIt() throws Exception {
		ProgramHandle handle = engine.core().services().workspace().get(programId);
		java.util.concurrent.atomic.AtomicReference<JsonObject> result =
			new java.util.concurrent.atomic.AtomicReference<>();
		Thread scan;
		long edited;
		synchronized (handle) {
			scan = new Thread(() -> result.set(engine.client("scan.run",
				params("programId", programId)).getAsJsonObject()), "test-scan");
			scan.start();
			waitUntilBlocked(scan);
			String entry = handle.program().getMinAddress().toString();
			engine.desktop("comment.set", params("programId", programId, "address", entry,
				"kind", "eol", "text", "edited during the scan", "expectedRevision",
				engine.revision(programId)));
			edited = engine.revision(programId);
		}
		scan.join(TimeUnit.SECONDS.toMillis(120));
		assertFalse(scan.isAlive());
		assertEquals(edited, result.get().get("revision").getAsLong());
		assertTrue(result.get().toString(), result.get().get("changedDuringScan").getAsBoolean());
		JsonObject saved = engine.client("scan.results", params("programId", programId))
				.getAsJsonObject();
		assertEquals(edited, saved.get("revision").getAsLong());

		JsonObject quiet = engine.client("scan.run", params("programId", programId))
				.getAsJsonObject();
		assertEquals(edited, quiet.get("revision").getAsLong());
		assertFalse(quiet.get("changedDuringScan").getAsBoolean());
	}

	static void waitUntilBlocked(Thread thread) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (thread.getState() != Thread.State.BLOCKED) {
			assertTrue("thread never blocked", System.nanoTime() < deadline);
			Thread.sleep(10);
		}
	}

	private static boolean lockWithin(Object monitor, int seconds) throws InterruptedException {
		Thread locker = new Thread(() -> {
			synchronized (monitor) {
				// Acquired: the monitor was free.
			}
		}, "test-locker");
		locker.setDaemon(true);
		locker.start();
		locker.join(TimeUnit.SECONDS.toMillis(seconds));
		return !locker.isAlive();
	}

	@Test
	public void rulesAreListedWithVersions() {
		JsonArray rules = engine.client("scan.rules", new JsonObject()).getAsJsonArray();
		assertEquals(BUILT_IN_RULES, rules.size());
		assertEquals(1, rules.get(0).getAsJsonObject().get("version").getAsInt());
	}

	@Test
	public void scansARealWindowsProgramQuicklyAndDeterministically() throws Exception {
		Path exe = Path.of("C:/Windows/System32/findstr.exe");
		Assume.assumeTrue("needs a Windows system binary", Files.isRegularFile(exe));
		String id = engine.desktop("program.import", params("path", exe.toString(), "name",
			"findstr.exe")).getAsJsonObject().get("programId").getAsString();
		engine.desktop("program.analyze", params("programId", id));
		long start = System.nanoTime();
		JsonObject first = engine.client("scan.run", params("programId", id)).getAsJsonObject();
		long seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start);
		assertTrue("scan took " + seconds + " s", seconds < 120);
		JsonArray firstFindings = allFindings(id);
		engine.client("scan.run", params("programId", id));
		assertEquals(firstFindings, allFindings(id));
		assertEquals(0, first.get("functionsSkipped").getAsInt());
		JsonObject sarif = engine.client("scan.sarif", params("programId", id)).getAsJsonObject();
		assertNotNull(sarif.getAsJsonArray("runs").get(0).getAsJsonObject()
				.getAsJsonArray("artifacts").get(0).getAsJsonObject().getAsJsonObject("hashes"));
	}

	private JsonArray allFindings(String id) {
		return engine.client("scan.results", params("programId", id, "limit", 1000))
				.getAsJsonObject().getAsJsonArray("items");
	}

	private JsonObject waitForJob(String id) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
		do {
			JsonObject job = engine.client("job.get", params("jobId", id)).getAsJsonObject();
			if (!"running".equals(job.get("state").getAsString())) {
				return job;
			}
			Thread.sleep(50);
		} while (System.nanoTime() < deadline);
		throw new AssertionError("Job did not finish: " + id);
	}

	@Test
	public void reportsIncludeTriageFindingsAndHistoryInBothFormats() {
		engine.client("scan.run", params("programId", programId));
		JsonObject md = engine.client("report.generate", params("programId", programId))
				.getAsJsonObject();
		assertEquals("vulnerable-report.md", md.get("fileName").getAsString());
		String markdown = md.get("content").getAsString();
		assertTrue(markdown.contains("## Findings"));
		assertTrue(markdown.contains("OPX001"));
		assertTrue(markdown.contains("scan.run"));
		JsonObject html = engine.client("report.generate",
			params("programId", programId, "format", "html")).getAsJsonObject();
		assertEquals("text/html", html.get("mediaType").getAsString());
		String page = html.get("content").getAsString();
		assertTrue(page.contains("OPX004"));
		assertFalse(page.contains("<script"));
	}
}
