/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;

import org.junit.Test;

public class BytePatternTest {

	private static byte[] bytes(int... values) {
		byte[] out = new byte[values.length];
		for (int i = 0; i < values.length; i++) {
			out[i] = (byte) values[i];
		}
		return out;
	}

	@Test
	public void parsesSpacedHexWithWildcards() {
		BytePattern pattern = BytePattern.parseHex("48 8b ?? 24");
		assertEquals(4, pattern.length());
		byte[] buf = bytes(0x90, 0x48, 0x8b, 0x44, 0x24, 0x48, 0x8b, 0x4c, 0x24);
		assertEquals(1, pattern.indexOf(buf, 0, buf.length));
		assertEquals(5, pattern.indexOf(buf, 2, buf.length));
		assertEquals(-1, pattern.indexOf(buf, 6, buf.length));
	}

	@Test
	public void parsesCompactHexAndNibbleWildcards() {
		BytePattern pattern = BytePattern.parseHex("e8?? 4?");
		byte[] buf = bytes(0xe8, 0x00, 0x41, 0xe8, 0x01, 0x52);
		assertEquals(0, pattern.indexOf(buf, 0, buf.length));
		assertEquals(-1, pattern.indexOf(buf, 1, buf.length));
		assertTrue(BytePattern.parseHex("?5").matchesAt(bytes(0x35), 0));
		assertFalse(BytePattern.parseHex("?5").matchesAt(bytes(0x36), 0));
	}

	@Test
	public void matchMustFitInBuffer() {
		BytePattern pattern = BytePattern.parseHex("aa bb");
		byte[] buf = bytes(0x00, 0xaa);
		assertEquals(-1, pattern.indexOf(buf, 0, buf.length));
	}

	@Test
	public void indexOfOnlyStartsBeforeLimit() {
		BytePattern pattern = BytePattern.parseHex("aa");
		byte[] buf = bytes(0x00, 0x00, 0xaa);
		assertEquals(-1, pattern.indexOf(buf, 0, 2));
		assertEquals(2, pattern.indexOf(buf, 0, 3));
	}

	@Test
	public void literalTextIgnoresAsciiCase() {
		BytePattern pattern = BytePattern.literal("Hello".getBytes(StandardCharsets.US_ASCII), true);
		byte[] buf = "say hELLO".getBytes(StandardCharsets.US_ASCII);
		assertEquals(4, pattern.indexOf(buf, 0, buf.length));
		BytePattern exact = BytePattern.literal("Hello".getBytes(StandardCharsets.US_ASCII), false);
		assertEquals(-1, exact.indexOf(buf, 0, buf.length));
	}

	@Test
	public void rejectsMalformedPatterns() {
		for (String bad : new String[] { "", "4", "zz", "?? ??", "48 8b 2", "123" }) {
			try {
				BytePattern.parseHex(bad);
				fail("accepted " + bad);
			}
			catch (IllegalArgumentException expected) {
				assertNotNull(expected.getMessage());
			}
		}
	}

	@Test
	public void rejectsPatternsLongerThanTheLimit() {
		try {
			BytePattern.parseHex("00 ".repeat(BytePattern.MAX_LENGTH + 1));
			fail("accepted an over-long pattern");
		}
		catch (IllegalArgumentException expected) {
			assertTrue(expected.getMessage().contains("256"));
		}
	}
}
