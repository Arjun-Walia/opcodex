/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import ghidra.program.model.address.*;
import ghidra.program.model.listing.*;
import ghidra.program.model.mem.MemoryAccessException;
import ghidra.program.model.mem.MemoryBlock;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.spi.EngineServices;

/**
 * Byte-pattern, text and instruction search. Each call does a bounded amount of work: when its
 * time budget runs out it returns what it found with {@code partial: true} and a cursor, so a
 * client can show progress and stop (cancel) between pages.
 */
final class SearchOps {

	static final long BUDGET_MS = 1500;
	private static final int CHUNK = 1 << 20;

	private SearchOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject bytes = Paging.addTo(FunctionOps.programParam());
		Schemas.property(bytes, "pattern",
			Schemas.string("Hex bytes with ?? or nibble wildcards, e.g. 48 8b ?? 24."), true);

		JsonObject text = Paging.addTo(FunctionOps.programParam());
		Schemas.property(text, "query", Schemas.string("Text to find."), true);
		Schemas.property(text, "in", Schemas.enumOf(
			"Where to look: symbol names, comments, defined strings, or raw memory (default names).",
			"names", "comments", "strings", "memory"), false);
		Schemas.property(text, "caseSensitive", Schemas.bool("Match case (default false)."), false);
		Schemas.property(text, "encoding",
			Schemas.enumOf("Encoding for memory search (default utf8).", "utf8", "utf16le"), false);

		JsonObject ins = Paging.addTo(FunctionOps.programParam());
		Schemas.property(ins, "mnemonic",
			Schemas.string("Mnemonic, with * and ? wildcards (case-insensitive)."), false);
		Schemas.property(ins, "operands",
			Schemas.string("Operand text, with * and ? wildcards (case-insensitive)."), false);
		Schemas.property(ins, "regex",
			Schemas.string("Regular expression over the whole instruction text."), false);

		return List.of(
			new Operation("search.bytes",
				"Finds a byte pattern with wildcards in initialized memory. Paged; each call is " +
					"time-bounded and may return partial: true with a cursor to continue.",
				OperationClass.READ, bytes, Schemas.any("A page of matches."),
				(ctx, params) -> searchBytes(FunctionOps.program(services, params), params)),
			new Operation("search.text",
				"Finds text in symbol names, comments, defined strings or raw memory. Paged and " +
					"time-bounded like search.bytes.",
				OperationClass.READ, text, Schemas.any("A page of matches."),
				(ctx, params) -> searchText(FunctionOps.program(services, params), params)),
			new Operation("search.instructions",
				"Finds instructions by mnemonic and operand pattern, or by regular expression. " +
					"Paged and time-bounded like search.bytes.",
				OperationClass.READ, ins, Schemas.any("A page of matching instructions."),
				(ctx, params) -> SearchListing.instructions(
					FunctionOps.program(services, params), params)));
	}

	/** Collects matches until the page is full or the time budget runs out. */
	static final class Collector {
		final JsonArray items = new JsonArray();
		final int limit;
		final long deadline = System.currentTimeMillis() + BUDGET_MS;
		String lastAddress;

		Collector(JsonObject params) {
			limit = Paging.limit(params);
		}

		boolean full() {
			return items.size() >= limit;
		}

		boolean outOfTime() {
			return System.currentTimeMillis() > deadline;
		}

		void add(JsonObject item, Address address) {
			items.add(item);
			lastAddress = address.toString();
		}

		JsonObject done() {
			return Paging.page(items, null);
		}

		JsonObject pageFull() {
			return Paging.page(items, lastAddress);
		}

		/** A page cut short by the time budget; scanning resumes after {@code scannedTo}. */
		JsonObject partial(String scannedTo) {
			JsonObject page = Paging.page(items, scannedTo);
			page.addProperty("partial", true);
			return page;
		}
	}

	/** The first address to search: the start, or the address after the cursor. */
	static Address resume(Program program, JsonObject params) throws RpcException {
		String cursor = Params.string(params, "cursor");
		if (cursor == null) {
			return program.getMinAddress();
		}
		return Params.address(program, "cursor", cursor).next();
	}

	private static JsonObject searchBytes(Program program, JsonObject params)
			throws RpcException {
		BytePattern pattern;
		try {
			pattern = BytePattern.parseHex(Params.requireString(params, "pattern"));
		}
		catch (IllegalArgumentException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, e.getMessage());
		}
		return scanMemory(program, pattern, params, null);
	}

	private static JsonObject searchText(Program program, JsonObject params) throws RpcException {
		String query = Params.requireString(params, "query");
		boolean caseSensitive = Boolean.TRUE.equals(bool(params, "caseSensitive"));
		String in = Params.string(params, "in");
		if (in == null || in.equals("names")) {
			return SearchListing.names(program, params, query, caseSensitive);
		}
		if (in.equals("comments")) {
			return SearchListing.comments(program, params, query, caseSensitive);
		}
		if (in.equals("strings")) {
			return SearchListing.strings(program, params, query, caseSensitive);
		}
		Charset charset = "utf16le".equals(Params.string(params, "encoding"))
				? StandardCharsets.UTF_16LE
				: StandardCharsets.UTF_8;
		BytePattern pattern;
		try {
			pattern = BytePattern.literal(query.getBytes(charset), !caseSensitive);
		}
		catch (IllegalArgumentException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, e.getMessage());
		}
		return scanMemory(program, pattern, params, charset);
	}

	private static Boolean bool(JsonObject params, String key) {
		return params.has(key) && !params.get(key).isJsonNull() ? params.get(key).getAsBoolean()
				: null;
	}

	/** Scans initialized blocks from the cursor; {@code charset} decodes matches as text. */
	private static JsonObject scanMemory(Program program, BytePattern pattern, JsonObject params,
			Charset charset) throws RpcException {
		Address from = resume(program, params);
		Collector out = new Collector(params);
		if (from == null) {
			return out.done();
		}
		for (MemoryBlock block : program.getMemory().getBlocks()) {
			if (!block.isInitialized() || block.getEnd().compareTo(from) < 0) {
				continue;
			}
			JsonObject page = scanBlock(program, block, from, pattern, charset, out);
			if (page != null) {
				return page;
			}
		}
		return out.done();
	}

	private static JsonObject scanBlock(Program program, MemoryBlock block, Address from,
			BytePattern pattern, Charset charset, Collector out) throws RpcException {
		Address blockStart = block.getStart();
		boolean sameSpace = from.getAddressSpace().equals(blockStart.getAddressSpace());
		long offset = sameSpace && from.compareTo(blockStart) > 0 ? from.subtract(blockStart) : 0;
		long size = block.getSize();
		while (offset < size) {
			int chunk = (int) Math.min(CHUNK, size - offset);
			int read = (int) Math.min(size - offset, (long) chunk + pattern.length() - 1);
			byte[] buf = new byte[read];
			Address chunkStart = blockStart.add(offset);
			try {
				block.getBytes(chunkStart, buf, 0, read);
			}
			catch (MemoryAccessException e) {
				throw new RpcException(ErrorCode.ENGINE_ERROR, "Can't read bytes at " + chunkStart);
			}
			for (int i = pattern.indexOf(buf, 0, chunk); i >= 0; i =
				pattern.indexOf(buf, i + 1, chunk)) {
				if (out.full()) {
					return out.pageFull();
				}
				Address hit = chunkStart.add(i);
				out.add(hit(program, hit, buf, i, pattern.length(), charset), hit);
			}
			offset += chunk;
			if (out.outOfTime() && offset < size) {
				return out.partial(blockStart.add(offset - 1).toString());
			}
		}
		return null;
	}

	private static JsonObject hit(Program program, Address address, byte[] buf, int at, int length,
			Charset charset) {
		JsonObject item = new JsonObject();
		item.addProperty("address", address.toString());
		item.addProperty("bytes", HexFormat.of().formatHex(buf, at, at + length));
		if (charset != null) {
			item.addProperty("text", new String(buf, at, length, charset));
		}
		MemoryBlock block = program.getMemory().getBlock(address);
		if (block != null) {
			item.addProperty("block", block.getName());
		}
		addFunction(program, address, item);
		return item;
	}

	static void addFunction(Program program, Address address, JsonObject item) {
		Function function = program.getFunctionManager().getFunctionContaining(address);
		if (function != null) {
			item.addProperty("function", function.getName(true));
		}
	}

	/** Compiles a * and ? wildcard pattern into a case-insensitive whole-text regex. */
	static Pattern glob(String glob) {
		StringBuilder regex = new StringBuilder();
		for (char c : glob.toCharArray()) {
			if (c == '*') {
				regex.append(".*");
			}
			else if (c == '?') {
				regex.append('.');
			}
			else {
				regex.append(Pattern.quote(String.valueOf(c)));
			}
		}
		return Pattern.compile(regex.toString(), Pattern.CASE_INSENSITIVE | Pattern.DOTALL);
	}

	static Pattern regex(String text) throws RpcException {
		try {
			return Pattern.compile(text, Pattern.CASE_INSENSITIVE);
		}
		catch (PatternSyntaxException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"regex isn't a valid regular expression: " + e.getDescription());
		}
	}
}
