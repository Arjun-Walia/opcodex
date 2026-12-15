/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import static org.junit.Assert.*;

import java.util.List;

import org.junit.*;

import ghidra.app.decompiler.DecompInterface;
import ghidra.app.decompiler.DecompileResults;
import ghidra.program.model.listing.Program;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import ghidra.util.task.TaskMonitor;

/** One test per built-in rule, against real call instructions and data. */
public class ScanRulesTest extends AbstractGhidraHeadlessIntegrationTest {

	private ScanPrograms programs;
	private DecompInterface decompiler;

	@Before
	public void setUp() throws Exception {
		programs = new ScanPrograms("scan", this);
	}

	@After
	public void tearDown() {
		if (decompiler != null) {
			decompiler.dispose();
		}
		programs.builder().dispose();
	}

	private List<Finding> scan(String ruleId) throws Exception {
		Program program = programs.builder().getProgram();
		decompiler = new DecompInterface();
		decompiler.toggleSyntaxTree(true);
		assertTrue(decompiler.openProgram(program));
		RuleSet rules = RuleSet.builtIn().select(List.of(ruleId));
		Scanner.Result result = new Scanner(rules).scan(program, null, f -> {
			DecompileResults r = decompiler.decompileFunction(f, 30, TaskMonitor.DUMMY);
			return r.getHighFunction();
		}, TaskMonitor.DUMMY);
		assertTrue("skipped: " + result.skipped(), result.skipped().isEmpty());
		return result.findings();
	}

	private static List<String> callees(List<Finding> findings) {
		return findings.stream().map(f -> f.evidence().get("callee").getAsString()).toList();
	}

	@Test
	public void dangerousApisAreFoundButConstantCommandsAndBoundedReadsAreNot() throws Exception {
		programs.dangerousCalls();
		List<Finding> findings = scan("OPX001");
		assertEquals(findings.toString(), List.of("strcpy", "system", "scanf"), callees(findings));
		Finding system = findings.get(1);
		assertEquals("medium", system.confidence());
		assertEquals("dangerous", system.function());
		assertEquals(0, system.evidence().get("argument").getAsInt());
		assertTrue(system.evidence().get("pcode").getAsString().contains("CALL"));
		assertEquals("%s", findings.get(2).evidence().get("format").getAsString());
	}

	@Test
	public void formatArgumentsThatAreNotConstantAreFound() throws Exception {
		programs.formatStrings();
		List<Finding> findings = scan("OPX002");
		assertEquals(findings.toString(), List.of("printf", "fprintf"), callees(findings));
		assertEquals(1, findings.get(1).evidence().get("argument").getAsInt());
		assertEquals("high", findings.get(0).severity());
	}

	@Test
	public void warnTakesItsFormatFirstSoAConstantFormatWithDataIsFine() throws Exception {
		programs.warnCalls();
		List<Finding> findings = scan("OPX002");
		assertEquals(findings.toString(), List.of("warn"), callees(findings));
		assertEquals(0, findings.get(0).evidence().get("argument").getAsInt());
	}

	@Test
	public void allocationSizesFromUncheckedMultiplicationAreFound() throws Exception {
		programs.allocations();
		List<Finding> findings = scan("OPX003");
		assertEquals(findings.toString(), 1, findings.size());
		assertEquals("alloc_unchecked", findings.get(0).function());
		assertTrue(findings.get(0).evidence().get("sizeComputation").getAsString()
				.contains("INT_MULT"));
	}

	@Test
	public void copiesWithRuntimeSizesAreFoundAndCheckedOnesRankLower() throws Exception {
		programs.copies();
		List<Finding> findings = scan("OPX004");
		assertEquals(findings.toString(), 2, findings.size());
		assertEquals("copy_sizes", findings.get(0).function());
		assertEquals("medium", findings.get(0).confidence());
		assertEquals("copy_checked", findings.get(1).function());
		assertEquals("low", findings.get(1).confidence());
	}

	@Test
	public void secretsAreFoundAndOrdinaryStringsAreNot() throws Exception {
		programs.secrets();
		List<Finding> findings = scan("OPX005");
		List<String> kinds = findings.stream()
				.map(f -> f.evidence().get("kind").getAsString())
				.toList();
		assertEquals(findings.toString(), List.of("private key", "AWS access key id",
			"credential assignment", "high-entropy string"), kinds);
		assertEquals("high", findings.get(0).confidence());
		assertEquals("low", findings.get(3).confidence());
		assertFalse("secrets are redacted in evidence",
			findings.get(1).evidence().get("excerpt").getAsString().contains("NN7EXAMPLE"));
	}

	@Test
	public void weakCryptoConstantsAreFoundInCodeAndTables() throws Exception {
		programs.cryptoConstants();
		List<Finding> findings = scan("OPX006");
		assertEquals(findings.toString(), 2, findings.size());
		assertEquals("md5_round", findings.get(0).function());
		assertEquals("MD5", findings.get(0).evidence().get("algorithm").getAsString());
		assertEquals("DES", findings.get(1).evidence().get("algorithm").getAsString());
	}

	@Test
	public void lengthsReadFromInputAndUsedUncheckedAreFound() throws Exception {
		programs.inputLengths();
		List<Finding> findings = scan("OPX007");
		assertEquals(findings.toString(), 1, findings.size());
		assertEquals("handle_packet", findings.get(0).function());
		assertEquals("low", findings.get(0).confidence());
		assertEquals("recv", findings.get(0).evidence().get("inputCalls").getAsString());
	}

	@Test
	public void scanningTwiceGivesTheSameFindings() throws Exception {
		programs.dangerousCalls();
		programs.copies();
		programs.secrets();
		List<Finding> first = scan("OPX001");
		decompiler.dispose();
		assertEquals(first, scan("OPX001"));
	}
}
