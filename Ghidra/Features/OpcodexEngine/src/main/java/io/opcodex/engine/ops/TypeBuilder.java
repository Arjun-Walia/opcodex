/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import ghidra.program.model.data.*;
import ghidra.program.model.listing.Program;
import io.opcodex.engine.rpc.RpcException;

/** Builds structures and unions from their JSON definitions (see {@link TypeSpecs}). */
final class TypeBuilder {

	static final int MAX_SIZE = 1 << 24;

	private TypeBuilder() {
	}

	/**
	 * A structure. Packed ones lay fields out by alignment; others place each field at its
	 * offset, or right after the previous field, and pad up to {@code size}.
	 */
	static StructureDataType structure(Program program, CategoryPath category, String name,
			JsonObject spec) throws RpcException {
		DataTypeManager dtm = program.getDataTypeManager();
		StructureDataType out = new StructureDataType(category, name, 0, dtm);
		boolean packed = spec.has("packed") && spec.get("packed").getAsBoolean();
		out.setPackingEnabled(packed);
		for (JsonElement element : TypeSpecs.members(spec, "fields")) {
			JsonObject field = element.getAsJsonObject();
			DataType type = TypeSpecs.fieldType(program, TypeSpecs.string(field, "type"));
			String fieldName = TypeSpecs.string(field, "name");
			String comment = field.has("comment") ? field.get("comment").getAsString() : null;
			if (packed) {
				out.add(type, fieldName, comment);
				continue;
			}
			int offset = field.has("offset") ? field.get("offset").getAsInt() : length(out);
			place(out, type, offset, fieldName, comment);
		}
		int size = spec.has("size") ? spec.get("size").getAsInt() : 0;
		if (!packed && size > length(out)) {
			if (size > MAX_SIZE) {
				throw Changes.invalid("A structure is at most 16 MiB.");
			}
			out.growStructure(size - length(out));
		}
		return out;
	}

	private static void place(StructureDataType out, DataType type, int offset, String name,
			String comment) throws RpcException {
		if (offset < 0 || offset > MAX_SIZE) {
			throw Changes.invalid("Field " + name + " has an offset outside 0–16 MiB.");
		}
		if (offset > length(out)) {
			out.growStructure(offset - length(out));
		}
		try {
			if (offset == length(out)) {
				out.add(type, type.getLength(), name, comment);
			}
			else {
				out.replaceAtOffset(offset, type, type.getLength(), name, comment);
			}
		}
		catch (IllegalArgumentException e) {
			throw Changes.invalid("Field " + name + " at offset " + offset +
				" overlaps another field: " + e.getMessage());
		}
	}

	/** The structure's size in bytes; an empty structure reports 1 but holds nothing. */
	private static int length(Structure structure) {
		return structure.isZeroLength() ? 0 : structure.getLength();
	}

	static UnionDataType union(Program program, CategoryPath category, String name,
			JsonObject spec) throws RpcException {
		UnionDataType out = new UnionDataType(category, name, program.getDataTypeManager());
		for (JsonElement element : TypeSpecs.members(spec, "fields")) {
			JsonObject field = element.getAsJsonObject();
			DataType type = TypeSpecs.fieldType(program, TypeSpecs.string(field, "type"));
			out.add(type, TypeSpecs.string(field, "name"),
				field.has("comment") ? field.get("comment").getAsString() : null);
		}
		return out;
	}
}
