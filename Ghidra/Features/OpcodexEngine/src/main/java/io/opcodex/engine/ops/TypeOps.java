/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.*;

import com.google.gson.*;

import ghidra.program.model.data.*;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;

/** Browsing data types in the program, the built-in types and bundled archives; editing them. */
final class TypeOps {

	static final String DEFINE = "type.define";
	static final String[] KINDS =
		{ "struct", "union", "enum", "typedef", "pointer", "array", "function", "builtin" };

	private TypeOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject list = Paging.addTo(sourceParams());
		Schemas.property(list, "query",
			Schemas.string("Only types whose name contains this text (case-insensitive)."), false);
		Schemas.property(list, "category",
			Schemas.string("Only types in this category or below, e.g. /net."), false);
		Schemas.property(list, "kind", Schemas.enumOf("Only types of this kind.", KINDS), false);

		JsonObject get = sourceParams();
		Schemas.property(get, "path", Schemas.string("Full type path, e.g. /geo/Point."), true);

		JsonObject define = FunctionOps.programParam();
		Schemas.property(define, "path",
			Schemas.string("Full path of the type to create or replace, e.g. /net/Header."), true);
		JsonObject definition = Schemas.any("{kind: struct|union|enum|typedef, ...}; see " +
			"type.get for the shape. Omit to delete the type.");
		definition.addProperty("type", "object");
		Schemas.property(define, "definition", definition, false);
		EditOps.revisionParam(define);

		return List.of(
			new Operation("type.list",
				"Lists data types in the program, the built-in types or a bundled archive, " +
					"filtered by name, category or kind. Paged.",
				OperationClass.READ, list, Schemas.any("A page of types."),
				(ctx, params) -> list(services, params)),
			new Operation("type.get",
				"Describes one data type: kind, size and its fields, values or base type.",
				OperationClass.READ, get, Schemas.any("The type."),
				(ctx, params) -> get(services, params)),
			new Operation("type.archives", "Lists the bundled data type archives.",
				OperationClass.READ, Schemas.object(), Schemas.any("Archive names."),
				(ctx, params) -> {
					JsonArray names = new JsonArray();
					TypeArchives.available().keySet().forEach(names::add);
					return names;
				}),
			new Operation(DEFINE,
				"Creates, replaces or deletes a structure, union, enum or typedef in the program. " +
					"Recorded in history and revertible.",
				OperationClass.WRITE, define, Schemas.any("New revision and history entry."),
				(ctx, params) -> define(services, ctx, params)));
	}

	private static JsonObject sourceParams() {
		JsonObject schema = FunctionOps.programParam();
		Schemas.property(schema, "source", Schemas.enumOf(
			"Where to look: the program (default), the built-in types, or an archive.", "program",
			"builtin", "archive"), false);
		Schemas.property(schema, "archive",
			Schemas.string("Archive name from type.archives, when source is archive."), false);
		return schema;
	}

	private static DataTypeManager manager(EngineServices services, JsonObject params)
			throws RpcException {
		String source = Objects.requireNonNullElse(Params.string(params, "source"), "program");
		return switch (source) {
			case "builtin" -> BuiltInDataTypeManager.getDataTypeManager();
			case "archive" -> TypeArchives.open(Params.requireString(params, "archive"));
			default -> FunctionOps.program(services, params).getDataTypeManager();
		};
	}

	private static JsonObject list(EngineServices services, JsonObject params)
			throws RpcException {
		DataTypeManager dtm = manager(services, params);
		String query = Params.string(params, "query");
		String needle = query == null ? null : query.toLowerCase(Locale.ROOT);
		String category = Params.string(params, "category");
		String kind = Params.string(params, "kind");
		List<DataType> all = new ArrayList<>();
		dtm.getAllDataTypes(all);
		List<JsonObject> matches = new ArrayList<>();
		all.stream()
				.filter(t -> needle == null ||
					t.getName().toLowerCase(Locale.ROOT).contains(needle))
				.filter(t -> category == null || t.getCategoryPath().getPath().startsWith(category))
				.filter(t -> kind == null ? !(t instanceof Pointer || t instanceof Array)
						: kind.equals(TypeResolver.kindOf(t)))
				.sorted(Comparator.comparing(DataType::getPathName))
				.forEach(t -> matches.add(summary(t)));
		return SymbolOps.offsetPage(matches, params);
	}

	static JsonObject summary(DataType type) {
		JsonObject out = new JsonObject();
		out.addProperty("path", type.getPathName());
		out.addProperty("name", type.getName());
		out.addProperty("category", type.getCategoryPath().getPath());
		out.addProperty("kind", TypeResolver.kindOf(type));
		out.addProperty("length", type.getLength());
		return out;
	}

	private static JsonObject get(EngineServices services, JsonObject params)
			throws RpcException {
		DataTypeManager dtm = manager(services, params);
		DataTypePath path = TypeSpecs.path(Params.requireString(params, "path"));
		DataType type = dtm.getDataType(path.getCategoryPath(), path.getDataTypeName());
		if (type == null) {
			throw new RpcException(ErrorCode.NOT_FOUND, "No type " + path.getPath());
		}
		JsonObject out = summary(type);
		TypeSpecs.describe(type).entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));
		out.addProperty("displayName", type.getDisplayName());
		String description = type.getDescription();
		if (description != null && !description.isEmpty()) {
			out.addProperty("description", description);
		}
		return out;
	}

	private static JsonObject define(EngineServices services, CallContext ctx, JsonObject params)
			throws RpcException {
		DataTypePath path = TypeSpecs.path(Params.requireString(params, "path"));
		JsonElement spec = params.get("definition");
		JsonObject definition = spec == null || spec.isJsonNull() ? null : spec.getAsJsonObject();
		JsonObject target = new JsonObject();
		target.addProperty("path", path.getPath());
		Changes.Check check = program -> {
			if (definition != null) {
				TypeSpecs.validate(program, path, definition);
			}
			else if (TypeSpecs.KIND.snapshot(program, target).isJsonNull()) {
				throw new RpcException(ErrorCode.NOT_FOUND, "No type " + path.getPath());
			}
		};
		Changes.Forward forward = program -> {
			JsonElement before = TypeSpecs.KIND.snapshot(program, target);
			TypeSpecs.KIND.restore(program, target, definition);
			JsonElement after = TypeSpecs.KIND.snapshot(program, target);
			String verb = definition == null ? "delete type " : before.isJsonNull() ? "create type "
					: "edit type ";
			return new Changes.Applied(target, before, after, verb + path.getPath(), null);
		};
		return Changes.apply(services, ctx, DEFINE, "Define type", params, check, forward, null);
	}
}
