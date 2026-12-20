/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import ghidra.app.decompiler.*;
import ghidra.program.model.listing.Function;
import ghidra.program.model.listing.Program;
import ghidra.util.task.TaskMonitor;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/**
 * A small pool of decompiler processes for one program; disposed when the program closes.
 * Closing wakes every waiter at once; a decompiler still in use when the pool closes is
 * disposed when it is returned, never while it is decompiling.
 */
final class DecompilerPool implements AutoCloseable {

	static final int SIZE = 2;
	private static final long WAIT_NANOS = TimeUnit.MINUTES.toNanos(5);

	private final Program program;
	private final List<DecompInterface> idle = new ArrayList<>();
	private final List<DecompInterface> all = new ArrayList<>();
	private boolean closed;

	DecompilerPool(Program program) {
		this.program = program;
	}

	/** The program's pool, created on first use; NOT_FOUND once the program has closed. */
	static DecompilerPool of(io.opcodex.engine.workspace.ProgramHandle handle)
			throws RpcException {
		try {
			return handle.attachment(DecompilerPool.class,
				() -> new DecompilerPool(handle.program()));
		}
		catch (IllegalStateException e) {
			throw new RpcException(ErrorCode.NOT_FOUND, "The program was closed.");
		}
	}

	DecompileResults decompile(Function function, int timeoutSec) throws RpcException {
		DecompInterface decompiler = borrow();
		try {
			DecompileResults results =
				decompiler.decompileFunction(function, timeoutSec, TaskMonitor.DUMMY);
			if (results == null || !results.decompileCompleted()) {
				String reason = results == null ? "no result" : results.getErrorMessage();
				if (results != null && results.isTimedOut()) {
					throw new RpcException(ErrorCode.CANCELLED,
						"Decompiling " + function.getName() + " took longer than " + timeoutSec +
							" s.");
				}
				throw new RpcException(ErrorCode.ENGINE_ERROR,
					"The decompiler couldn't finish " + function.getName() + ": " + reason);
			}
			return results;
		}
		finally {
			release(decompiler);
		}
	}

	/** Takes an idle decompiler, starts one if the pool isn't full, or waits for one. */
	synchronized DecompInterface borrow() throws RpcException {
		long deadline = System.nanoTime() + WAIT_NANOS;
		while (true) {
			if (closed) {
				throw new RpcException(ErrorCode.NOT_FOUND, "The program was closed.");
			}
			if (!idle.isEmpty()) {
				return idle.remove(idle.size() - 1);
			}
			if (all.size() < SIZE) {
				DecompInterface created = start();
				all.add(created);
				return created;
			}
			long left = deadline - System.nanoTime();
			if (left <= 0) {
				throw new RpcException(ErrorCode.CANCELLED, "Timed out waiting for a decompiler.");
			}
			try {
				TimeUnit.NANOSECONDS.timedWait(this, left);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new RpcException(ErrorCode.CANCELLED, "Decompile was cancelled.");
			}
		}
	}

	/** Returns a borrowed decompiler; after close it is disposed instead. */
	synchronized void release(DecompInterface decompiler) {
		if (closed) {
			decompiler.dispose();
			return;
		}
		idle.add(decompiler);
		notifyAll();
	}

	private DecompInterface start() throws RpcException {
		DecompInterface created = new DecompInterface();
		created.toggleCCode(true);
		created.toggleSyntaxTree(true);
		created.setSimplificationStyle("decompile");
		// Show comments people and agents add, not only those the analysis produced.
		DecompileOptions options = new DecompileOptions();
		options.grabFromProgram(program);
		options.setEOLCommentIncluded(true);
		options.setPRECommentIncluded(true);
		created.setOptions(options);
		if (!created.openProgram(program)) {
			String message = created.getLastMessage();
			created.dispose();
			throw new RpcException(ErrorCode.ENGINE_ERROR,
				"The decompiler couldn't start: " + message);
		}
		return created;
	}

	@Override
	public synchronized void close() {
		closed = true;
		idle.forEach(DecompInterface::dispose);
		idle.clear();
		all.clear();
		notifyAll();
	}
}
