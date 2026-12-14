/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.workspace;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import ghidra.program.database.ProgramBuilder;
import ghidra.test.AbstractGhidraHeadlessIntegrationTest;

public class ProgramHandleTest extends AbstractGhidraHeadlessIntegrationTest {

	@Test
	public void noHelperIsAttachedAfterTheProgramCloses() throws Exception {
		ProgramBuilder builder = new ProgramBuilder("handle", ProgramBuilder._X64, this);
		try {
			ProgramHandle handle = new ProgramHandle("id", builder.getProgram(), 1);
			handle.shutdown();
			AtomicInteger created = new AtomicInteger();
			try {
				handle.attachment(AutoCloseable.class, () -> {
					created.incrementAndGet();
					return () -> {
					};
				});
				fail("attachment after shutdown");
			}
			catch (IllegalStateException expected) {
				// The program was closed.
			}
			assertEquals(0, created.get());
		}
		finally {
			builder.dispose();
		}
	}
}
