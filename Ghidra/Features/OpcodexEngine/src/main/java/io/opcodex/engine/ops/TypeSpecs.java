/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.Set;

import com.google.gson.*;

import ghidra.program.model.data.*;
import ghidra.program.model.listing.Program;
import io.opcodex.engine.rpc.RpcException;

/**
 * Structures, unions, enums and typedefs as JSON definitions, both ways. A definition is
 * <pre>
 * {kind: struct, packed?, size?, fields: [{name, type, offset?, comment?}]}
 * {kind: union, fields: [{name, type, comment?}]}
 * {kind: enum, size: 1|2|4|8, values: [{name, value, comment?}]}
 * {kind: typedef, type}
 * </pre>
 */
final class TypeSpecs {

	static final Set<String> EDITABLE = Set.of("struct", "union", "enum", "typedef");
	static final int MAX_MEMBERS = 4096;

	/** Target {path}; value: the definition, or null when no such type exists. */
	static final Changes.Kind KIND = new Changes.Kind() {
		@Override
		public JsonElement snapshot(Program program, JsonObject target) throws RpcException {
			DataTypePath path = path(target.get("path").getAsString());
			DataType type = program.getDataTypeManager()
					.getDataType(path.getCategoryPath(), path.getDataTypeName());
			return type == null ? JsonNull.INSTANCE : describe(type);
		}

		@Override
		public void restore(Program program, JsonObject target, JsonElement value)
				throws Exception {
			String path = target.get("path").getAsString();
			if (value == null || value.isJsonNull()) {
				remove(program, path(path));
			}
			else {
				define(program, path(path), value.getAsJsonObject());
			}
		}
	};

	private TypeSpecs() {
	}

	static DataTypePath path(String text) throws RpcException {
		String trimmed = text == null ? "" : text.strip();
		int slash = trimmed.lastIndexOf('/');
		if (!trimmed.startsWith("/") || slash == trimmed.length() - 1) {
			throw Changes.invalid("path must be a full type path such as /net/Header.");
		}
		String category = slash == 0 ? "/" : trimmed.substring(0, slash);
		return new DataTypePath(new CategoryPath(category), trimmed.substring(slash + 1));
	}

	/** Describes any type; editable kinds carry their members. */
	static JsonObject describe(DataType type) {
		JsonObject out = new JsonObject();
		String kind = TypeResolver.kindOf(type);
		out.addProperty("kind", kind);
		if (type instanceof Structure s) {
			out.addProperty("packed", s.isPackingEnabled());
			if (!s.isPackingEnabled()) {
				out.addProperty("size", s.getLength());
			}
			out.add("fields", fields(s.getDefinedComponents()));
		}
		else if (type instanceof Union u) {
			out.add("fields", fields(u.getComponents()));
		}
		else if (type instanceof ghidra.program.model.data.Enum e) {
			out.addProperty("size", e.getLength());
			JsonArray values = new JsonArray();
			for (String name : e.getNames()) {
				JsonObject v = new JsonObject();
				v.addProperty("name", name);
				v.addProperty("value", e.getValue(name));
				String comment = e.getComment(name);
				if (comment != null && !comment.isEmpty()) {
					v.addProperty("comment", comment);
				}
				values.add(v);
			}
			out.add("values", values);
		}
		else if (type instanceof TypeDef t) {
			out.addProperty("type", t.getDataType().getPathName());
		}
		return out;
	}

	private static JsonArray fields(DataTypeComponent[] components) {
		JsonArray out = new JsonArray();
		for (DataTypeComponent c : components) {
			JsonObject f = new JsonObject();
			f.addProperty("name", c.getFieldName() == null ? c.getDefaultFieldName()
					: c.getFieldName());
			f.addProperty("type", c.getDataType().getPathName());
			f.addProperty("typeName", c.getDataType().getDisplayName());
			f.addProperty("offset", c.getOffset());
			f.addProperty("length", c.getLength());
			if (c.getComment() != null && !c.getComment().isEmpty()) {
				f.addProperty("comment", c.getComment());
			}
			out.add(f);
		}
		return out;
	}

	/** Checks a definition without changing the program. */
	static void validate(Program program, DataTypePath path, JsonObject spec)
			throws RpcException {
		String kind = string(spec, "kind");
		if (!EDITABLE.contains(kind)) {
			throw Changes.invalid("kind must be struct, union, enum or typedef.");
		}
		switch (kind) {
			case "typedef" -> TypeResolver.resolve(program, string(spec, "type"));
			case "enum" -> enumOf(program.getDataTypeManager(), path, spec);
			default -> {
				for (JsonElement field : members(spec, "fields")) {
					String type = string(field.getAsJsonObject(), "type");
					if (!refersTo(type, path.getDataTypeName())) {
						fieldType(program, type);
					}
				}
			}
		}
	}

	/** Whether a field type such as {@code Node *} names the type being defined. */
	private static boolean refersTo(String type, String name) {
		String base = type.replaceAll("[*\\s]|\\[\\d*\\]", "");
		return base.equals(name) && type.contains("*");
	}

	static DataType fieldType(Program program, String text) throws RpcException {
		DataType type = TypeResolver.resolve(program, text);
		if (type.getLength() <= 0) {
			throw Changes.invalid(text + " has no fixed size and can't be a field.");
		}
		return type;
	}

	/** Creates or replaces the type at {@code path}. */
	static void define(Program program, DataTypePath path, JsonObject spec) throws Exception {
		validate(program, path, spec);
		DataTypeManager dtm = program.getDataTypeManager();
		CategoryPath category = path.getCategoryPath();
		String name = path.getDataTypeName();
		String kind = string(spec, "kind");
		DataType existing = dtm.getDataType(category, name);
		if (existing == null && (kind.equals("struct") || kind.equals("union"))) {
			// An empty shell first, so fields such as "Node *" can point at the type itself.
			DataType shell = kind.equals("struct") ? new StructureDataType(category, name, 0, dtm)
					: new UnionDataType(category, name, dtm);
			existing = dtm.addDataType(shell, DataTypeConflictHandler.DEFAULT_HANDLER);
		}
		DataType built = switch (kind) {
			case "typedef" -> new TypedefDataType(category, name,
				TypeResolver.resolve(program, string(spec, "type")), dtm);
			case "enum" -> enumOf(dtm, path, spec);
			case "union" -> TypeBuilder.union(program, category, name, spec);
			default -> TypeBuilder.structure(program, category, name, spec);
		};
		if (existing == null) {
			dtm.addDataType(built, DataTypeConflictHandler.DEFAULT_HANDLER);
		}
		else if (existing instanceof Composite c && sameComposite(c, built)) {
			c.replaceWith(built);
		}
		else {
			dtm.replaceDataType(existing, built, true);
		}
	}

	private static boolean sameComposite(Composite existing, DataType built) {
		return existing instanceof Structure && built instanceof Structure ||
			existing instanceof Union && built instanceof Union;
	}

	static void remove(Program program, DataTypePath path) {
		DataTypeManager dtm = program.getDataTypeManager();
		DataType type = dtm.getDataType(path.getCategoryPath(), path.getDataTypeName());
		if (type != null) {
			dtm.remove(type);
		}
	}

	private static EnumDataType enumOf(DataTypeManager dtm, DataTypePath path, JsonObject spec)
			throws RpcException {
		int size = spec.has("size") ? spec.get("size").getAsInt() : 4;
		if (size != 1 && size != 2 && size != 4 && size != 8) {
			throw Changes.invalid("An enum's size is 1, 2, 4 or 8 bytes.");
		}
		EnumDataType out =
			new EnumDataType(path.getCategoryPath(), path.getDataTypeName(), size, dtm);
		for (JsonElement element : members(spec, "values")) {
			JsonObject value = element.getAsJsonObject();
			try {
				out.add(string(value, "name"), value.get("value").getAsLong(),
					value.has("comment") ? value.get("comment").getAsString() : null);
			}
			catch (IllegalArgumentException | NullPointerException | UnsupportedOperationException e) {
				throw Changes.invalid("Bad enum value " + value + ": " + e.getMessage());
			}
		}
		return out;
	}

	static JsonArray members(JsonObject spec, String key) throws RpcException {
		JsonElement members = spec.get(key);
		if (members == null || !members.isJsonArray()) {
			throw Changes.invalid(key + " must be an array.");
		}
		JsonArray array = members.getAsJsonArray();
		if (array.size() > MAX_MEMBERS) {
			throw Changes.invalid("At most " + MAX_MEMBERS + " " + key + ".");
		}
		for (JsonElement member : array) {
			if (!member.isJsonObject()) {
				throw Changes.invalid("Each of " + key + " must be an object.");
			}
		}
		return array;
	}

	static String string(JsonObject spec, String key) throws RpcException {
		JsonElement value = spec.get(key);
		if (value == null || !value.isJsonPrimitive() || value.getAsString().isBlank()) {
			throw Changes.invalid(key + " is required in the definition.");
		}
		return value.getAsString().strip();
	}
}
