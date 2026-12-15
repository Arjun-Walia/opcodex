/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import static org.junit.Assert.*;

import java.util.*;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class RuleSetTest {

	@Test
	public void builtInRulesLoadWithUniqueIdsAndVersions() throws Exception {
		RuleSet rules = RuleSet.builtIn();
		assertEquals(7, rules.all().size());
		Set<String> kinds = new HashSet<>();
		for (Rule rule : rules.all()) {
			assertTrue(rule.id(), rule.id().matches("OPX\\d{3}"));
			assertTrue(rule.version() >= 1);
			assertNotNull(rule.cwe());
			kinds.add(rule.kind());
			// Every rule builds a detector from its data.
			if (Detectors.isCallKind(rule.kind())) {
				assertFalse(rule.id(), Detectors.callDetector(rule).targets().isEmpty());
			}
			else {
				assertNotNull(Detectors.dataDetector(rule));
			}
		}
		assertEquals(RuleSet.KINDS, kinds);
	}

	@Test
	public void selectingUnknownRulesFails() throws Exception {
		RuleSet rules = RuleSet.builtIn();
		assertEquals(1, rules.select(List.of("OPX002")).all().size());
		assertThrows(IllegalArgumentException.class, () -> rules.select(List.of("OPX999")));
	}

	@Test
	public void invalidRulesAreRejected() {
		JsonObject rule = JsonParser.parseString("{\"id\":\"X1\",\"name\":\"x\",\"version\":1," +
			"\"kind\":\"dangerous-call\",\"severity\":\"critical\",\"confidence\":\"high\"," +
			"\"shortDescription\":\"s\",\"fullDescription\":\"f\",\"help\":\"h\",\"calls\":[]}")
				.getAsJsonObject();
		assertThrows(IllegalArgumentException.class, () -> Rule.fromJson(rule));
		rule.addProperty("severity", "high");
		rule.addProperty("kind", "telepathy");
		Rule parsed = Rule.fromJson(rule);
		assertThrows(IllegalArgumentException.class, () -> new RuleSet(List.of(parsed)));
	}

	@Test
	public void importAndDecorationPrefixesAreNormalized() {
		assertEquals("strcpy", CallSites.normalize("__imp_strcpy"));
		assertEquals("strcpy", CallSites.normalize("_strcpy"));
		assertEquals("WinExec", CallSites.normalize("_WinExec@8"));
		assertEquals("_Znwm", CallSites.normalize("_Znwm"));
		assertEquals("??2@YAPEAX_K@Z", CallSites.normalize("??2@YAPEAX_K@Z"));
	}

	private static java.util.regex.Pattern credentialAssignment() throws Exception {
		Rule secrets = RuleSet.builtIn().select(List.of("OPX005")).all().get(0);
		for (var element : secrets.config().getAsJsonArray("patterns")) {
			JsonObject pattern = element.getAsJsonObject();
			if (pattern.get("label").getAsString().equals("credential assignment")) {
				return java.util.regex.Pattern.compile(pattern.get("regex").getAsString());
			}
		}
		throw new AssertionError("no credential assignment pattern");
	}

	@Test
	public void credentialAssignmentIgnoresErrorMessagesAboutPasswords() throws Exception {
		java.util.regex.Pattern pattern = credentialAssignment();
		for (String message : List.of("Cannot read password: Permission denied",
			"secret: Unavailable", "Invalid api_key: missing", "password: %s")) {
			assertFalse(message, pattern.matcher(message).find());
		}
	}

	@Test
	public void credentialAssignmentFindsAssignedAndQuotedSecrets() throws Exception {
		java.util.regex.Pattern pattern = credentialAssignment();
		for (String value : List.of("password=\"hunter2!\"", "password=hunter2secret",
			"api_key = 'abcdefgh'", "client_secret: \"s3cr3tvalue\"", "pwd: hunter22")) {
			assertTrue(value, pattern.matcher(value).find());
		}
	}

	@Test
	public void secretsAreRedactedAndEntropyIsMeasured() {
		String redacted = DataRules.Secrets.redact("AKIAIOSFODNN7EXAMPLE");
		assertEquals("AKIAIOSF…MPLE", redacted);
		assertEquals(0.0, DataRules.Secrets.bitsPerChar("aaaa"), 1e-9);
		assertEquals(5.0, DataRules.Secrets.bitsPerChar("abcdefghijklmnopqrstuvwxyz012345"), 1e-9);
	}
}
