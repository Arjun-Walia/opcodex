/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.io.IOException;
import java.nio.file.*;

import com.google.gson.JsonObject;

import ghidra.app.util.exporter.OriginalFileExporter;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;

/** Writes the originally imported file with the program's byte patches applied. */
final class ExportBinary {

	static final String NAME = "program.exportBinary";

	private ExportBinary() {
	}

	static Operation operation(EngineServices services) {
		JsonObject params = FunctionOps.programParam();
		Schemas.property(params, "path",
			Schemas.string("Absolute path of the file to write."), true);
		Schemas.property(params, "overwrite",
			Schemas.bool("Replace an existing file (default false: refuse)."), false);
		return new Operation(NAME,
			"Writes the original file in its original format with the program's byte patches " +
				"applied. Refuses to replace an existing file unless overwrite is true.",
			OperationClass.WRITE, params, Schemas.any("The path and size written."),
			(ctx, p) -> export(services, ctx, p));
	}

	private static JsonObject export(EngineServices services, CallContext ctx, JsonObject params)
			throws RpcException {
		String pathText = Params.requireString(params, "path");
		Params.requireLocalPath(ctx, "path", pathText);
		Path path;
		try {
			path = Path.of(pathText.strip());
		}
		catch (InvalidPathException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, "path isn't a valid file path.");
		}
		if (!path.isAbsolute()) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, "path must be absolute.");
		}
		boolean overwrite = params.has("overwrite") && params.get("overwrite").getAsBoolean();
		if (Files.isDirectory(path)) {
			throw new RpcException(ErrorCode.INVALID_PARAMS, "path is a folder; name a file.");
		}
		if (Files.exists(path) && !overwrite) {
			throw new RpcException(ErrorCode.CONFLICT,
				path + " already exists. Pass overwrite: true to replace it.");
		}
		Program program = FunctionOps.program(services, params);
		if (program.getMemory().getAllFileBytes().isEmpty()) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"This program wasn't imported from a file, so there's no original file to export.");
		}
		long size = write(program, path);
		JsonObject out = new JsonObject();
		out.addProperty("path", path.toString());
		out.addProperty("bytes", size);
		return out;
	}

	/** Exports to a temporary file beside the target, then moves it into place. */
	private static long write(Program program, Path path) throws RpcException {
		Path temp = null;
		try {
			Path dir = path.toAbsolutePath().getParent();
			Files.createDirectories(dir);
			temp = Files.createTempFile(dir, ".opcodex-export", ".tmp");
			OriginalFileExporter exporter = new OriginalFileExporter();
			if (!exporter.export(temp.toFile(), program, null, TaskMonitor.DUMMY)) {
				Msg.error(ExportBinary.class, "Export failed: " + exporter.getMessageLog());
				throw new RpcException(ErrorCode.ENGINE_ERROR,
					"Couldn't export the file. See the engine log.");
			}
			Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
			return Files.size(path);
		}
		catch (IOException | ghidra.app.util.exporter.ExporterException e) {
			Msg.error(ExportBinary.class, "Export to " + path + " failed", e);
			throw new RpcException(ErrorCode.ENGINE_ERROR,
				"Couldn't write " + path + ": " + e.getMessage());
		}
		finally {
			if (temp != null) {
				try {
					Files.deleteIfExists(temp);
				}
				catch (IOException e) {
					Msg.warn(ExportBinary.class, "Couldn't remove " + temp);
				}
			}
		}
	}
}
