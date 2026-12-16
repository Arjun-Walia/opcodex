/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.workspace;

import static org.junit.Assert.*;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import ghidra.framework.model.DomainFile;
import ghidra.util.exception.VersionException;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

public class ProgramOpenerTest {

	/** A project file saved by an older version: opening refuses unless upgrading is allowed. */
	private static DomainFile oldFile(List<Boolean> upgradeFlags) {
		return (DomainFile) Proxy.newProxyInstance(DomainFile.class.getClassLoader(),
			new Class<?>[] { DomainFile.class }, (proxy, method, args) -> {
				switch (method.getName()) {
					case "getName":
						return "old.exe";
					case "getDomainObject":
						boolean upgrade = (Boolean) args[1];
						upgradeFlags.add(upgrade);
						throw new VersionException(true);
					default:
						throw new UnsupportedOperationException(method.getName());
				}
			});
	}

	@Test
	public void openingNeverUpgradesSilently() {
		List<Boolean> flags = new ArrayList<>();
		try {
			ProgramOpener.open(oldFile(flags), this, false);
			fail("An old program must not open without consent");
		}
		catch (RpcException e) {
			assertEquals(ErrorCode.CONFLICT, e.code());
			assertTrue(e.detail().get("upgradeRequired").getAsBoolean());
			assertTrue(e.getMessage(), e.getMessage().contains("program.upgrade"));
		}
		assertEquals(List.of(false), flags);
	}

	@Test
	public void upgradeIsRequestedOnlyWithConsent() {
		List<Boolean> flags = new ArrayList<>();
		try {
			ProgramOpener.open(oldFile(flags), this, true);
		}
		catch (RpcException e) {
			// The fake file can't actually upgrade.
		}
		assertEquals(List.of(true), flags);
	}
}
