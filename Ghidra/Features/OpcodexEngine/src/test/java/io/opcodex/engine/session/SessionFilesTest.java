/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.session;

import static org.junit.Assert.*;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class SessionFilesTest {

	@Test
	public void sessionFilesAreUserOnly() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		SessionFiles.write(dir, "secret-token", 41234, "community", "1.0");

		Path token = dir.resolve(SessionFiles.TOKEN_FILE);
		Path engine = dir.resolve(SessionFiles.ENGINE_FILE);
		assertEquals("secret-token", Files.readString(token, StandardCharsets.UTF_8).trim());
		JsonObject info = JsonParser.parseString(Files.readString(engine)).getAsJsonObject();
		assertEquals(41234, info.get("port").getAsInt());
		assertEquals(ProcessHandle.current().pid(), info.get("pid").getAsLong());
		assertEquals("community", info.get("edition").getAsString());
		assertEquals("1.0", info.get("apiVersion").getAsString());

		for (Path file : List.of(token, engine)) {
			PosixFileAttributeView posix =
				Files.getFileAttributeView(file, PosixFileAttributeView.class);
			if (posix != null) {
				assertEquals(Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
					posix.readAttributes().permissions());
				continue;
			}
			AclFileAttributeView acl = Files.getFileAttributeView(file, AclFileAttributeView.class);
			assertNotNull("Expected POSIX or ACL file attributes", acl);
			UserPrincipal owner = file.getFileSystem()
					.getUserPrincipalLookupService()
					.lookupPrincipalByName(System.getProperty("user.name"));
			List<AclEntry> entries = acl.getAcl();
			assertFalse(entries.isEmpty());
			for (AclEntry entry : entries) {
				assertEquals(owner, entry.principal());
			}
		}
	}

	private static long deadPid() throws Exception {
		String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
		Process process = new ProcessBuilder(java, "-version").redirectErrorStream(true).start();
		process.getInputStream().readAllBytes();
		process.waitFor();
		return process.pid();
	}

	private static void writeEngineFile(Path dir, long pid, int port) throws Exception {
		Files.createDirectories(dir);
		Files.writeString(dir.resolve(SessionFiles.ENGINE_FILE),
			"{\"port\":" + port + ",\"pid\":" + pid + "}\n");
		Files.writeString(dir.resolve(SessionFiles.TOKEN_FILE), "other-token\n");
	}

	@Test
	public void deleteKeepsFilesThatAnotherEngineWrote() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		long other = ProcessHandle.current().parent().orElseThrow().pid();
		writeEngineFile(dir, other, 1);
		SessionFiles.delete(dir);
		assertTrue(Files.exists(dir.resolve(SessionFiles.ENGINE_FILE)));
		assertTrue(Files.exists(dir.resolve(SessionFiles.TOKEN_FILE)));
	}

	@Test
	public void deleteRemovesFilesThisProcessWrote() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		SessionFiles.write(dir, "secret-token", 41234, "community", "1.0");
		SessionFiles.delete(dir);
		assertFalse(Files.exists(dir.resolve(SessionFiles.ENGINE_FILE)));
		assertFalse(Files.exists(dir.resolve(SessionFiles.TOKEN_FILE)));
	}

	@Test
	public void secondEngineIsRefusedWhileTheFirstServes() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		long other = ProcessHandle.current().parent().orElseThrow().pid();
		try (ServerSocket listening = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			writeEngineFile(dir, other, listening.getLocalPort());
			try {
				SessionFiles.write(dir, "secret-token", 41234, "community", "1.0");
				fail("A second engine host must be refused");
			}
			catch (SessionFiles.EngineRunningException expected) {
				assertEquals(other, expected.pid());
			}
		}
		assertEquals("other-token",
			Files.readString(dir.resolve(SessionFiles.TOKEN_FILE)).trim());
	}

	@Test
	public void staleFilesOfAStoppedEngineAreReplaced() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		writeEngineFile(dir, deadPid(), 1);
		SessionFiles.write(dir, "secret-token", 41234, "community", "1.0");
		assertEquals("secret-token",
			Files.readString(dir.resolve(SessionFiles.TOKEN_FILE)).trim());
	}

	@Test
	public void aclNamesTheCurrentUserBySidNotByName() throws Exception {
		Path dir = Files.createTempDirectory("opcodex-session");
		if (Files.getFileAttributeView(dir, AclFileAttributeView.class) == null ||
			Files.getFileAttributeView(dir, PosixFileAttributeView.class) != null) {
			return; // Windows only.
		}
		String realName = System.getProperty("user.name");
		System.setProperty("user.name", "opcodex-no-such-user");
		try {
			SessionFiles.write(dir, "secret-token", 41234, "community", "1.0");
		}
		finally {
			System.setProperty("user.name", realName);
		}
		UserPrincipal me = dir.getFileSystem()
				.getUserPrincipalLookupService()
				.lookupPrincipalByName(realName);
		for (AclEntry entry : Files.getFileAttributeView(dir.resolve(SessionFiles.TOKEN_FILE),
			AclFileAttributeView.class).getAcl()) {
			assertEquals(me, entry.principal());
		}
	}
}
