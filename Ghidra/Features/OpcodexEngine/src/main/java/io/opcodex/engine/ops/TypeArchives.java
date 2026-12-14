/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.io.IOException;
import java.util.*;

import generic.jar.ResourceFile;
import ghidra.framework.Application;
import ghidra.program.model.data.DataType;
import ghidra.program.model.data.FileDataTypeManager;
import ghidra.util.Msg;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/** The data type archives (.gdt) that ship with the engine, opened read-only on first use. */
final class TypeArchives {

	private static final Map<String, FileDataTypeManager> OPEN = new HashMap<>();

	private TypeArchives() {
	}

	/** Archive names (file names without .gdt), sorted. */
	static synchronized SortedMap<String, ResourceFile> available() {
		SortedMap<String, ResourceFile> out = new TreeMap<>();
		for (ResourceFile file : Application.findFilesByExtensionInApplication(".gdt")) {
			out.put(file.getName().replaceFirst("\\.gdt$", ""), file);
		}
		return out;
	}

	static synchronized FileDataTypeManager open(String name) throws RpcException {
		FileDataTypeManager dtm = OPEN.get(name);
		if (dtm != null) {
			return dtm;
		}
		ResourceFile file = available().get(name);
		if (file == null) {
			throw new RpcException(ErrorCode.NOT_FOUND,
				"No type archive named " + name + ". See type.archives.");
		}
		try {
			dtm = FileDataTypeManager.openFileArchive(file, false);
		}
		catch (IOException e) {
			Msg.error(TypeArchives.class, "Couldn't open " + file, e);
			throw new RpcException(ErrorCode.ENGINE_ERROR, "Couldn't open the archive " + name);
		}
		OPEN.put(name, dtm);
		return dtm;
	}

	/** Resolves {@code archive:<name>:<path>}. */
	static DataType resolve(String spec) throws RpcException {
		String rest = spec.substring("archive:".length());
		int colon = rest.indexOf(':');
		if (colon <= 0) {
			throw Changes.invalid("Write archive types as archive:<name>:/<path>.");
		}
		DataType type = open(rest.substring(0, colon)).getDataType(rest.substring(colon + 1));
		if (type == null) {
			throw Changes.invalid("The archive has no type " + rest.substring(colon + 1));
		}
		return type;
	}
}
