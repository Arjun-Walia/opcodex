/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static org.junit.Assert.*;

import java.util.concurrent.*;

import org.junit.*;

import ghidra.app.decompiler.DecompInterface;
import ghidra.program.database.ProgramBuilder;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

public class DecompilerPoolTest extends AbstractGhidraHeadlessIntegrationTest {

	private ProgramBuilder builder;

	@Before
	public void setUp() throws Exception {
		builder = new ProgramBuilder("pool", ProgramBuilder._X64, this);
		builder.createMemory(".text", "0x1000", 0x100);
	}

	@After
	public void tearDown() {
		builder.dispose();
	}

	@Test
	public void closeWakesWaitersAndDisposesDecompilersStillInUse() throws Exception {
		DecompilerPool pool = new DecompilerPool(builder.getProgram());
		DecompInterface a = pool.borrow();
		DecompInterface b = pool.borrow();
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try {
			Future<DecompInterface> waiter = executor.submit(pool::borrow);
			Thread.sleep(200);
			assertFalse("all decompilers are busy", waiter.isDone());
			pool.close();
			try {
				waiter.get(5, TimeUnit.SECONDS);
				fail("A waiter must not get a decompiler from a closed pool");
			}
			catch (ExecutionException e) {
				assertEquals(ErrorCode.NOT_FOUND, ((RpcException) e.getCause()).code());
			}
			assertNotNull("in-use decompilers stay usable until returned", a.getProgram());
			pool.release(a);
			pool.release(b);
			// Ghidra disposes decompilers on a background thread.
			assertTrue("returned after close: disposed", disposedSoon(a));
			assertTrue(disposedSoon(b));
			try {
				pool.borrow();
				fail("borrow after close");
			}
			catch (RpcException e) {
				assertEquals(ErrorCode.NOT_FOUND, e.code());
			}
		}
		finally {
			executor.shutdownNow();
		}
	}

	private static boolean disposedSoon(DecompInterface decompiler) throws InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (decompiler.getProgram() != null && System.nanoTime() < deadline) {
			Thread.sleep(20);
		}
		return decompiler.getProgram() == null;
	}
}
