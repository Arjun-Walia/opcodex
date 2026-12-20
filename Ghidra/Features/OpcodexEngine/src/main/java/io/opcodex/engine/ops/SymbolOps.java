/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.*;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import ghidra.program.model.address.Address;
import ghidra.program.model.address.AddressIterator;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.program.model.symbol.*;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.spi.EngineServices;

/** Symbols, imports and exports. */
final class SymbolOps {

	static final String[] TYPES = { "function", "label", "namespace", "class", "library",
		"parameter", "local", "global" };
	static final String[] SOURCES = { "default", "analysis", "imported", "user" };

	private SymbolOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject list = Paging.addTo(FunctionOps.programParam());
		Schemas.property(list, "name",
			Schemas.string("Only symbols whose name contains this text (case-insensitive)."), false);
		Schemas.property(list, "type", Schemas.enumOf("Only symbols of this type.", TYPES), false);
		Schemas.property(list, "namespace",
			Schemas.string("Only symbols in this namespace (full name, e.g. crypto or std::io)."),
			false);
		Schemas.property(list, "source",
			Schemas.enumOf("Only symbols from this source.", SOURCES), false);
		return List.of(
			new Operation("symbol.list",
				"Lists the program's symbols (functions, labels, namespaces, classes, imports), " +
					"a page at a time, filtered by name, type, namespace or source.",
				OperationClass.READ, list, Schemas.any("A page of symbols."),
				(ctx, params) -> list(FunctionOps.program(services, params), params)),
			new Operation("program.imports",
				"Lists imported functions and data by library, with how often each is referenced.",
				OperationClass.READ, Paging.addTo(FunctionOps.programParam()),
				Schemas.any("A page of imports."),
				(ctx, params) -> imports(FunctionOps.program(services, params), params)),
			new Operation("program.exports",
				"Lists the program's exported entry points.", OperationClass.READ,
				Paging.addTo(FunctionOps.programParam()), Schemas.any("A page of exports."),
				(ctx, params) -> exports(FunctionOps.program(services, params), params)));
	}

	private record Filter(String name, String type, String namespace, String source) {
		boolean matches(Symbol symbol) {
			if (name != null &&
				!symbol.getName().toLowerCase(Locale.ROOT).contains(name)) {
				return false;
			}
			if (type != null && !type.equals(typeOf(symbol))) {
				return false;
			}
			if (source != null && !source.equals(sourceOf(symbol.getSource()))) {
				return false;
			}
			return namespace == null ||
				namespace.equals(symbol.getParentNamespace().getName(true));
		}
	}

	private static JsonObject list(Program program, JsonObject params) throws RpcException {
		String name = Params.string(params, "name");
		Filter filter = new Filter(name == null ? null : name.toLowerCase(Locale.ROOT),
			Params.string(params, "type"), Params.string(params, "namespace"),
			Params.string(params, "source"));
		long skip = cursorId(params);
		int limit = Paging.limit(params);
		JsonArray items = new JsonArray();
		long index = 0;
		// The cursor is the position, among matching symbols, of the next one to return.
		for (Symbol symbol : program.getSymbolTable().getAllSymbols(false)) {
			if (!filter.matches(symbol) || index++ < skip) {
				continue;
			}
			if (items.size() == limit) {
				return Paging.page(items, Long.toString(index - 1));
			}
			items.add(describe(symbol));
		}
		return Paging.page(items, null);
	}

	private static long cursorId(JsonObject params) throws RpcException {
		String cursor = Params.string(params, "cursor");
		if (cursor == null) {
			return 0;
		}
		try {
			long position = Long.parseLong(cursor);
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

	static JsonObject describe(Symbol symbol) {
		JsonObject item = new JsonObject();
		item.addProperty("id", symbol.getID());
		item.addProperty("name", symbol.getName());
		item.addProperty("fullName", symbol.getName(true));
		item.addProperty("type", typeOf(symbol));
		item.addProperty("address", symbol.getAddress().toString());
		item.addProperty("namespace", symbol.getParentNamespace().getName(true));
		item.addProperty("source", sourceOf(symbol.getSource()));
		item.addProperty("primary", symbol.isPrimary());
		item.addProperty("external", symbol.isExternal());
		return item;
	}

	static String typeOf(Symbol symbol) {
		SymbolType type = symbol.getSymbolType();
		if (type == SymbolType.FUNCTION) {
			return "function";
		}
		if (type == SymbolType.LABEL) {
			return "label";
		}
		if (type == SymbolType.CLASS) {
			return "class";
		}
		if (type == SymbolType.LIBRARY) {
			return "library";
		}
		if (type == SymbolType.PARAMETER) {
			return "parameter";
		}
		if (type == SymbolType.LOCAL_VAR) {
			return "local";
		}
		if (type == SymbolType.GLOBAL_VAR) {
			return "global";
		}
		return "namespace";
	}

	static String sourceOf(SourceType source) {
		return switch (source) {
			case DEFAULT -> "default";
			case ANALYSIS, AI -> "analysis";
			case IMPORTED -> "imported";
			default -> "user";
		};
	}

	private static JsonObject imports(Program program, JsonObject params) throws RpcException {
		ExternalManager externals = program.getExternalManager();
		ReferenceManager refs = program.getReferenceManager();
		List<JsonObject> all = new ArrayList<>();
		for (String library : externals.getExternalLibraryNames()) {
			ExternalLocationIterator locations = externals.getExternalLocations(library);
			while (locations.hasNext()) {
				ExternalLocation location = locations.next();
				JsonObject item = new JsonObject();
				item.addProperty("library", library);
				item.addProperty("name", location.getLabel());
				String original = location.getOriginalImportedName();
				if (original != null) {
					item.addProperty("originalName", original);
				}
				item.addProperty("address", location.getExternalSpaceAddress().toString());
				item.addProperty("function", location.isFunction());
				Symbol symbol = location.getSymbol();
				item.addProperty("references", symbol == null ? 0
						: refs.getReferenceCountTo(symbol.getAddress()));
				all.add(item);
			}
		}
		return offsetPage(all, params);
	}

	private static JsonObject exports(Program program, JsonObject params) throws RpcException {
		SymbolTable symbols = program.getSymbolTable();
		List<JsonObject> all = new ArrayList<>();
		AddressIterator entries = symbols.getExternalEntryPointIterator();
		while (entries.hasNext()) {
			Address address = entries.next();
			Symbol primary = symbols.getPrimarySymbol(address);
			Function function = program.getFunctionManager().getFunctionAt(address);
			JsonObject item = new JsonObject();
			item.addProperty("address", address.toString());
			item.addProperty("name", primary == null ? address.toString() : primary.getName(true));
			item.addProperty("function", function != null);
			all.add(item);
		}
		return offsetPage(all, params);
	}

	/** Pages a small, fully built list; the cursor is the index of the next item. */
	static JsonObject offsetPage(List<JsonObject> all, JsonObject params) throws RpcException {
		int start = 0;
		String cursor = Params.string(params, "cursor");
		if (cursor != null) {
			try {
				start = Integer.parseInt(cursor);
			}
			catch (NumberFormatException e) {
				start = -1;
			}
			if (start < 0 || start > all.size()) {
				throw new RpcException(ErrorCode.INVALID_PARAMS,
					"cursor must be the nextCursor of a previous page.");
			}
		}
		int end = Math.min(all.size(), start + Paging.limit(params));
		JsonArray items = new JsonArray();
		all.subList(start, end).forEach(items::add);
		return Paging.page(items, end < all.size() ? Integer.toString(end) : null);
	}
}
