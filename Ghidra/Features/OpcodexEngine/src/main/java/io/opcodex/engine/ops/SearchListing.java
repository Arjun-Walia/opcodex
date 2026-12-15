/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.HexFormat;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import com.google.gson.JsonObject;

import ghidra.program.model.address.*;
import ghidra.program.model.data.StringDataInstance;
import ghidra.program.model.listing.*;
import ghidra.program.model.mem.MemoryAccessException;
import ghidra.program.model.symbol.Namespace;
import ghidra.program.model.symbol.Symbol;
import ghidra.program.util.DefinedStringIterator;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/** Searches over listing objects: names, comments, defined strings and instructions. */
final class SearchListing {

	/** How often a scan checks its time budget. */
	private static final int CHECK_EVERY = 512;

	private SearchListing() {
	}

	private static Predicate<String> contains(String query, boolean caseSensitive) {
		if (caseSensitive) {
			return text -> text != null && text.contains(query);
		}
		String needle = query.toLowerCase(Locale.ROOT);
		return text -> text != null && text.toLowerCase(Locale.ROOT).contains(needle);
	}

	/** Symbol names, including function parameters and locals (shown at their function). */
	static JsonObject names(Program program, JsonObject params, String query,
			boolean caseSensitive) throws RpcException {
		Predicate<String> match = contains(query, caseSensitive);
		long skip = cursorId(params);
		SearchOps.Collector out = new SearchOps.Collector(params);
		long index = 0;
		// The cursor is the position in the symbol table of the next symbol to look at.
		for (Symbol symbol : program.getSymbolTable().getAllSymbols(false)) {
			if (index++ < skip) {
				continue;
			}
			if (index % CHECK_EVERY == 0 && out.outOfTime()) {
				return out.partial(Long.toString(index - 1));
			}
			Address address = locate(program, symbol);
			if (address == null || !match.test(symbol.getName())) {
				continue;
			}
			if (out.full()) {
				return Paging.page(out.items, Long.toString(index - 1));
			}
			JsonObject item = new JsonObject();
			item.addProperty("address", address.toString());
			item.addProperty("kind", SymbolOps.typeOf(symbol));
			item.addProperty("text", symbol.getName(true));
			SearchOps.addFunction(program, address, item);
			out.add(item, address);
		}
		return out.done();
	}

	/** Where to show a symbol: its address, or its function's entry for variables. */
	private static Address locate(Program program, Symbol symbol) {
		Address address = symbol.getAddress();
		if (address.isMemoryAddress()) {
			return address;
		}
		Namespace parent = symbol.getParentNamespace();
		if (parent instanceof Function function) {
			return function.getEntryPoint();
		}
		return null;
	}

	private static long cursorId(JsonObject params) throws RpcException {
		String cursor = Params.string(params, "cursor");
		try {
			long position = cursor == null ? 0 : Long.parseLong(cursor);
			if (position < 0) {
				throw new NumberFormatException();
			}
			return position;
		}
		catch (NumberFormatException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"cursor must be the nextCursor of a previous page.");
		}
	}

	static JsonObject comments(Program program, JsonObject params, String query,
			boolean caseSensitive) throws RpcException {
		Predicate<String> match = contains(query, caseSensitive);
		SearchOps.Collector out = new SearchOps.Collector(params);
		Address from = SearchOps.resume(program, params);
		if (from == null) {
			return out.done();
		}
		Listing listing = program.getListing();
		AddressSetView scope = program.getMemory().intersect(
			new AddressSet(from, program.getMaxAddress()));
		AddressIterator addresses = listing.getCommentAddressIterator(scope, true);
		int seen = 0;
		while (addresses.hasNext()) {
			Address address = addresses.next();
			if (++seen % CHECK_EVERY == 0 && out.outOfTime()) {
				return out.partial(address.previous().toString());
			}
			for (CommentType type : CommentType.values()) {
				String comment = listing.getComment(type, address);
				if (!match.test(comment)) {
					continue;
				}
				if (out.full()) {
					return out.pageFull();
				}
				JsonObject item = new JsonObject();
				item.addProperty("address", address.toString());
				item.addProperty("kind", type.name().toLowerCase(Locale.ROOT));
				item.addProperty("text", comment);
				SearchOps.addFunction(program, address, item);
				out.add(item, address);
				break;
			}
		}
		return out.done();
	}

	static JsonObject strings(Program program, JsonObject params, String query,
			boolean caseSensitive) throws RpcException {
		Predicate<String> match = contains(query, caseSensitive);
		SearchOps.Collector out = new SearchOps.Collector(params);
		Address from = SearchOps.resume(program, params);
		if (from == null) {
			return out.done();
		}
		AddressSetView scope = program.getMemory().intersect(
			new AddressSet(from, program.getMaxAddress()));
		int seen = 0;
		for (Data data : DefinedStringIterator.forProgram(program, scope)) {
			if (++seen % CHECK_EVERY == 0 && out.outOfTime()) {
				return out.partial(data.getAddress().previous().toString());
			}
			String value = StringDataInstance.getStringDataInstance(data).getStringValue();
			if (!match.test(value)) {
				continue;
			}
			if (out.full()) {
				return out.pageFull();
			}
			JsonObject item = new JsonObject();
			item.addProperty("address", data.getAddress().toString());
			item.addProperty("kind", "string");
			item.addProperty("text", value);
			out.add(item, data.getAddress());
		}
		return out.done();
	}

	static JsonObject instructions(Program program, JsonObject params) throws RpcException {
		Predicate<Instruction> match = instructionMatcher(params);
		SearchOps.Collector out = new SearchOps.Collector(params);
		Address from = SearchOps.resume(program, params);
		if (from == null) {
			return out.done();
		}
		int seen = 0;
		for (Instruction ins : program.getListing().getInstructions(from, true)) {
			if (++seen % CHECK_EVERY == 0 && out.outOfTime()) {
				return out.partial(ins.getAddress().previous().toString());
			}
			if (!match.test(ins)) {
				continue;
			}
			if (out.full()) {
				return out.pageFull();
			}
			JsonObject item = new JsonObject();
			item.addProperty("address", ins.getAddress().toString());
			item.addProperty("text", ins.toString());
			item.addProperty("bytes", bytes(ins));
			SearchOps.addFunction(program, ins.getAddress(), item);
			out.add(item, ins.getAddress());
		}
		return out.done();
	}

	private static Predicate<Instruction> instructionMatcher(JsonObject params)
			throws RpcException {
		String mnemonic = Params.string(params, "mnemonic");
		String operands = Params.string(params, "operands");
		String regex = Params.string(params, "regex");
		if (mnemonic == null && operands == null && regex == null) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"Give a mnemonic, operands or regex to search for.");
		}
		Pattern m = mnemonic == null ? null : SearchOps.glob(mnemonic.strip());
		Pattern o = operands == null ? null : SearchOps.glob(operands.strip());
		Pattern r = regex == null ? null : SearchOps.regex(regex);
		return ins -> {
			String text = ins.toString();
			String mn = ins.getMnemonicString();
			String ops = text.length() > mn.length() ? text.substring(mn.length()).strip() : "";
			return (m == null || m.matcher(mn).matches()) &&
				(o == null || o.matcher(ops).matches()) && (r == null || r.matcher(text).find());
		};
	}

	private static String bytes(Instruction ins) {
		try {
			return HexFormat.of().formatHex(ins.getBytes());
		}
		catch (MemoryAccessException e) {
			return "";
		}
	}
}
