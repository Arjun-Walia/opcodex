/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.workspace;

import com.google.gson.JsonObject;

import ghidra.framework.model.DomainFile;
import ghidra.framework.model.DomainObject;
import ghidra.program.model.listing.Program;
import ghidra.util.Msg;
import ghidra.util.exception.VersionException;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/**
 * Opens programs from the project. A program saved by an older version is never upgraded
 * silently: upgrading rewrites the user's file so older tools can't open it again, so it needs
 * an explicit {@code program.upgrade}.
 */
final class ProgramOpener {

	private ProgramOpener() {
	}

	static Program open(DomainFile file, Object consumer, boolean upgrade) throws RpcException {
		try {
			DomainObject object = file.getDomainObject(consumer, upgrade, false, TaskMonitor.DUMMY);
			if (!(object instanceof Program program)) {
				object.release(consumer);
				throw new RpcException(ErrorCode.INVALID_PARAMS, file.getName() + " is not a program.");
			}
			return program;
		}
		catch (VersionException e) {
			throw versionError(file.getName(), e);
		}
		catch (RpcException e) {
			throw e;
		}
		catch (Exception e) {
			Msg.error(ProgramOpener.class, "Could not open " + file.getName(), e);
			throw new RpcException(ErrorCode.ENGINE_ERROR,
				"Could not open " + file.getName() + ". See the engine log.");
		}
	}

	private static RpcException versionError(String name, VersionException e) {
		JsonObject detail = new JsonObject();
		detail.addProperty("upgradeRequired", e.isUpgradable());
		if (e.isUpgradable()) {
			return new RpcException(ErrorCode.CONFLICT, name + " was saved by an older version. " +
				"Opening it here upgrades the file, and older versions can't open it afterwards. " +
				"Upgrade it with program.upgrade if you agree.", detail);
		}
		return new RpcException(ErrorCode.CONFLICT,
			name + " was saved by a newer version and can't be opened here.", detail);
	}
}
