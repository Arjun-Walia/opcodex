/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import ghidra.program.model.data.*;
import ghidra.program.model.listing.Program;
import ghidra.util.data.DataTypeParser;
import ghidra.util.data.DataTypeParser.AllowedDataTypes;
import ghidra.util.exception.CancelledException;
import io.opcodex.engine.rpc.RpcException;

/**
 * Turns a type written by a person or agent into a data type: a full path such as
 * {@code /geo/Point}, a C-like name with pointers and arrays such as {@code char *} or
 * {@code Point[4]}, or {@code archive:<name>:<path>} for a type from a bundled archive.
 */
final class TypeResolver {

	private TypeResolver() {
	}

	static DataType resolve(Program program, String text) throws RpcException {
		String spec = text == null ? "" : text.strip();
		if (spec.isEmpty()) {
			throw Changes.invalid("type is required.");
		}
		if (spec.startsWith("archive:")) {
			return TypeArchives.resolve(spec);
		}
		DataTypeManager dtm = program.getDataTypeManager();
		if (spec.startsWith("/")) {
			DataType byPath = dtm.getDataType(spec);
			if (byPath == null) {
				byPath = BuiltInDataTypeManager.getDataTypeManager().getDataType(spec);
			}
			if (byPath != null) {
				return byPath;
			}
		}
		try {
			DataType parsed =
				new DataTypeParser(dtm, dtm, null, AllowedDataTypes.ALL).parse(spec);
			if (parsed == null) {
				throw Changes.invalid("Unknown type: " + spec);
			}
			return parsed;
		}
		catch (InvalidDataTypeException e) {
			throw Changes.invalid("Unknown type " + spec + ": " + e.getMessage());
		}
		catch (CancelledException e) {
			throw Changes.invalid("Unknown type: " + spec);
		}
	}

	/** The short kind name used across the type operations. */
	static String kindOf(DataType type) {
		if (type instanceof Structure) {
			return "struct";
		}
		if (type instanceof Union) {
			return "union";
		}
		if (type instanceof ghidra.program.model.data.Enum) {
			return "enum";
		}
		if (type instanceof TypeDef) {
			return "typedef";
		}
		if (type instanceof Pointer) {
			return "pointer";
		}
		if (type instanceof Array) {
			return "array";
		}
		if (type instanceof FunctionDefinition) {
			return "function";
		}
		return "builtin";
	}
}
