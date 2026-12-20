/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A byte sequence with per-nibble wildcards, such as {@code 48 8b ?? 24} or {@code e8 4?}, or a
 * literal that may ignore ASCII case.
 */
final class BytePattern {

	static final int MAX_LENGTH = 256;

	private final byte[] values;
	private final byte[] masks;
	private final boolean ignoreCase;

	private BytePattern(byte[] values, byte[] masks, boolean ignoreCase) {
		this.values = values;
		this.masks = masks;
		this.ignoreCase = ignoreCase;
	}

	/** Parses hex bytes separated by spaces or written together; ?? or ? is any byte. */
	static BytePattern parseHex(String text) {
		List<String> tokens = tokens(text == null ? "" : text.strip());
		if (tokens.isEmpty()) {
			throw new IllegalArgumentException("The pattern is empty. Write bytes like 48 8b ?? 24.");
		}
		if (tokens.size() > MAX_LENGTH) {
			throw new IllegalArgumentException("Patterns are at most " + MAX_LENGTH + " bytes.");
		}
		byte[] values = new byte[tokens.size()];
		byte[] masks = new byte[tokens.size()];
		boolean fixed = false;
		for (int i = 0; i < tokens.size(); i++) {
			String token = tokens.get(i).equals("?") ? "??" : tokens.get(i);
			int hi = nibble(token.charAt(0), token);
			int lo = nibble(token.charAt(1), token);
			values[i] = (byte) ((Math.max(hi, 0) << 4) | Math.max(lo, 0));
			masks[i] = (byte) ((hi < 0 ? 0 : 0xf0) | (lo < 0 ? 0 : 0x0f));
			fixed |= masks[i] != 0;
		}
		if (!fixed) {
			throw new IllegalArgumentException("The pattern needs at least one known byte.");
		}
		return new BytePattern(values, masks, false);
	}

	/** An exact byte sequence; with {@code ignoreCase}, ASCII letters match either case. */
	static BytePattern literal(byte[] bytes, boolean ignoreCase) {
		if (bytes.length == 0 || bytes.length > MAX_LENGTH) {
			throw new IllegalArgumentException(
				"Search text must be 1 to " + MAX_LENGTH + " bytes long.");
		}
		byte[] masks = new byte[bytes.length];
		java.util.Arrays.fill(masks, (byte) 0xff);
		byte[] values = bytes.clone();
		if (ignoreCase) {
			for (int i = 0; i < values.length; i++) {
				values[i] = fold(values[i]);
			}
		}
		return new BytePattern(values, masks, ignoreCase);
	}

	private static List<String> tokens(String text) {
		List<String> out = new ArrayList<>();
		for (String word : text.split("\\s+")) {
			if (word.isEmpty()) {
				continue;
			}
			if (word.equals("?") || word.length() == 2) {
				out.add(word);
				continue;
			}
			if (word.length() % 2 != 0) {
				throw new IllegalArgumentException("'" + word +
					"' isn't whole bytes. Write two hex digits or ?? per byte.");
			}
			for (int i = 0; i < word.length(); i += 2) {
				out.add(word.substring(i, i + 2));
			}
		}
		return out;
	}

	/** The value of a hex digit, or -1 for a ? wildcard. */
	private static int nibble(char c, String token) {
		if (c == '?') {
			return -1;
		}
		int value = Character.digit(c, 16);
		if (value < 0) {
			throw new IllegalArgumentException(
				"'" + token + "' isn't a hex byte. Use 00-ff, or ?? for any byte.");
		}
		return value;
	}

	private static byte fold(byte b) {
		return b >= 'A' && b <= 'Z' ? (byte) (b + ('a' - 'A')) : b;
	}

	int length() {
		return values.length;
	}

	boolean matchesAt(byte[] buf, int offset) {
		if (offset < 0 || offset + values.length > buf.length) {
			return false;
		}
		for (int i = 0; i < values.length; i++) {
			byte b = ignoreCase ? fold(buf[offset + i]) : buf[offset + i];
			if ((b & masks[i]) != (values[i] & masks[i])) {
				return false;
			}
		}
		return true;
	}

	/**
	 * The first offset in {@code [from, limit)} where the whole pattern matches inside
	 * {@code buf}, or -1.
	 */
	int indexOf(byte[] buf, int from, int limit) {
		int last = Math.min(limit, buf.length - values.length + 1);
		for (int i = Math.max(0, from); i < last; i++) {
			if (matchesAt(buf, i)) {
				return i;
			}
		}
		return -1;
	}

	@Override
	public String toString() {
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < values.length; i++) {
			if (i > 0) {
				out.append(' ');
			}
			out.append(masks[i] == 0 ? "??"
					: String.format(Locale.ROOT, "%02x", values[i] & 0xff));
		}
		return out.toString();
	}
}
