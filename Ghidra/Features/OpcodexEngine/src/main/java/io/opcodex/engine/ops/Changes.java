/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.Map;

import com.google.gson.*;

import ghidra.program.model.listing.Program;
import io.opcodex.engine.journal.JournalEntry;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;
import io.opcodex.engine.workspace.Workspace;

/**
 * Journaled edits whose state is captured as a snapshot of what they touched (bytes, listing
 * units, a data type, a variable type or a signature). The journal keeps the snapshot before and
 * after; reverting restores the "before" snapshot if the target still matches the "after" one.
 */
final class Changes {

	/** How one kind of target is read and restored. */
	interface Kind {
		JsonElement snapshot(Program program, JsonObject target) throws RpcException;

		void restore(Program program, JsonObject target, JsonElement value) throws Exception;
	}

	/** Validates a request on the writer thread before the transaction starts. */
	@FunctionalInterface
	interface Check {
		void check(Program program) throws RpcException;
	}

	/** Applies a forward edit and reports what it changed. */
	@FunctionalInterface
	interface Forward {
		Applied apply(Program program) throws Exception;
	}

	/** What a forward edit changed, a one-line summary, and extra fields for the result. */
	record Applied(JsonObject target, JsonElement before, JsonElement after, String summary,
			JsonObject extra) {
	}

	private static final Map<String, Kind> KINDS = Map.of(
		PatchOps.PATCH, PatchOps.BYTES,
		PatchOps.ASSEMBLE, PatchOps.BYTES,
		ListingOps.CODE, ListingSnapshot.KIND,
		ListingOps.DATA, ListingSnapshot.KIND,
		ListingOps.CLEAR, ListingSnapshot.KIND,
		TypeOps.DEFINE, TypeSpecs.KIND,
		VariableOps.RETYPE, VariableOps.VARIABLE,
		VariableOps.SIGNATURE, VariableOps.SIGNATURE_KIND);

	private Changes() {
	}

	static boolean revertible(String op) {
		return KINDS.containsKey(op);
	}

	/** Runs a journaled edit: revision check, validation, the edit, then the journal entry. */
	static JsonObject apply(EngineServices services, CallContext ctx, String op, String txName,
			JsonObject params, Check check, Forward forward, String revertOf) throws RpcException {
		String programId = Params.requireString(params, "programId");
		long expected = Params.requireLong(params, "expectedRevision");
		Workspace.Precheck precheck = (program, revision) -> {
			if (revision != expected) {
				throw new RpcException(ErrorCode.STALE_REVISION,
					"The program changed since revision " + expected + " (now " + revision +
						"). Read it again.");
			}
			check.check(program);
		};
		Workspace.Written<Applied> written =
			services.workspace().write(programId, txName, precheck, forward::apply);
		Applied applied = written.value();
		JournalEntry entry = new JournalEntry(JournalEntry.newId(), JournalEntry.now(),
			ctx.actor(), op, programId, written.revisionBefore(), written.revisionAfter(),
			applied.target(), applied.before(), applied.after(), revertOf, applied.summary());
		EditOps.append(services, entry);
		JsonObject out = new JsonObject();
		out.addProperty("revision", written.revisionAfter());
		out.addProperty("entryId", entry.id());
		if (applied.extra() != null) {
			applied.extra().entrySet().forEach(e -> out.add(e.getKey(), e.getValue()));
		}
		return out;
	}

	/** Reverts a journaled edit, refusing with CONFLICT if its target changed again since. */
	static JsonObject revert(EngineServices services, CallContext ctx, JournalEntry entry,
			JsonObject params) throws RpcException {
		Kind kind = KINDS.get(entry.op());
		JsonObject target = entry.target();
		JsonElement before = orNull(entry.before());
		JsonElement after = orNull(entry.after());
		Check check = program -> {
			if (!kind.snapshot(program, target).equals(after)) {
				throw new RpcException(ErrorCode.CONFLICT,
					"That was changed again after this edit; nothing was reverted.");
			}
		};
		Forward forward = program -> {
			kind.restore(program, target, before);
			return new Applied(target, after, kind.snapshot(program, target),
				"revert " + (entry.summary() == null ? entry.op() : entry.summary()), null);
		};
		return apply(services, ctx, entry.op(), "Revert " + entry.op(), params, check, forward,
			entry.id());
	}

	static JsonElement orNull(JsonElement value) {
		return value == null ? JsonNull.INSTANCE : value;
	}

	/** Unwraps an exception thrown by Ghidra into a client-facing error. */
	static RpcException invalid(String message) {
		return new RpcException(ErrorCode.INVALID_PARAMS, message);
	}
}
