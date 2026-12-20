/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Test;

import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/** Moving an exported file into place without replacing a file that appeared meanwhile. */
public class ExportBinaryTest {

	@Test
	public void moveRefusesATargetThatAppearedAfterTheCheckUnlessOverwriting() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-export-test");
		Path target = dir.resolve("out.bin");
		Path temp = Files.writeString(dir.resolve("temp.tmp"), "patched", StandardCharsets.UTF_8);
		Files.writeString(target, "someone else's file", StandardCharsets.UTF_8);

		RpcException e = assertThrows(RpcException.class,
			() -> ExportBinary.moveIntoPlace(temp, target, false));
		assertEquals(ErrorCode.CONFLICT, e.code());
		assertEquals("someone else's file", Files.readString(target, StandardCharsets.UTF_8));

		ExportBinary.moveIntoPlace(temp, target, true);
		assertEquals("patched", Files.readString(target, StandardCharsets.UTF_8));
	}

	@Test
	public void moveCreatesANewTarget() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-export-test");
		Path target = dir.resolve("new.bin");
		Path temp = Files.writeString(dir.resolve("temp.tmp"), "patched", StandardCharsets.UTF_8);
		ExportBinary.moveIntoPlace(temp, target, false);
		assertEquals("patched", Files.readString(target, StandardCharsets.UTF_8));
		assertFalse(Files.exists(temp));
	}
}
