/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.session;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.util.EnumSet;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Writes the files a CLI or MCP client uses to find and authenticate to a running engine host.
 * Both files are readable only by the current user.
 */
public final class SessionFiles {

	public static final String TOKEN_FILE = "client.token";
	public static final String ENGINE_FILE = "engine.json";

	private static final int PROBE_TIMEOUT_MS = 500;

	/** Another engine host is serving from the same session folder. */
	public static final class EngineRunningException extends IOException {
		private final long pid;

		EngineRunningException(long pid, int port) {
			super("Another Opcodex engine (pid " + pid + ") is already serving on port " + port +
				". Use it, or stop it first.");
			this.pid = pid;
		}

		public long pid() {
			return pid;
		}
	}

	private record Owner(long pid, int port) {
	}

	private SessionFiles() {
	}

	/**
	 * Writes the session files. Refuses with {@link EngineRunningException} while another live
	 * engine still serves from {@code dir}; files left by a stopped engine are replaced.
	 */
	public static void write(Path dir, String clientToken, int port, String edition,
			String apiVersion) throws IOException {
		Files.createDirectories(dir);
		Owner owner = readOwner(dir);
		if (owner != null && owner.pid() != ProcessHandle.current().pid() && isServing(owner)) {
			throw new EngineRunningException(owner.pid(), owner.port());
		}
		restrictToUser(dir, true);
		writePrivate(dir.resolve(TOKEN_FILE), clientToken + "\n");
		JsonObject info = new JsonObject();
		info.addProperty("port", port);
		info.addProperty("pid", ProcessHandle.current().pid());
		info.addProperty("edition", edition);
		info.addProperty("apiVersion", apiVersion);
		writePrivate(dir.resolve(ENGINE_FILE), info.toString() + "\n");
	}

	/** Removes the session files, if this process wrote them. */
	public static void delete(Path dir) {
		Owner owner = readOwner(dir);
		if (owner == null || owner.pid() != ProcessHandle.current().pid()) {
			return; // Another engine's files (or none): leave them alone.
		}
		for (String name : List.of(ENGINE_FILE, TOKEN_FILE)) {
			try {
				Files.deleteIfExists(dir.resolve(name));
			}
			catch (IOException e) {
				// Best effort at shutdown; a stale file is detected by its pid.
			}
		}
	}

	/** The pid and port recorded in {@code engine.json}, or null when absent or unreadable. */
	private static Owner readOwner(Path dir) {
		try {
			JsonObject info = JsonParser.parseString(
				Files.readString(dir.resolve(ENGINE_FILE), StandardCharsets.UTF_8)).getAsJsonObject();
			return new Owner(info.get("pid").getAsLong(), info.get("port").getAsInt());
		}
		catch (IOException | RuntimeException e) {
			return null;
		}
	}

	/** True when the recorded process is alive and still accepts connections on its port. */
	private static boolean isServing(Owner owner) {
		if (!ProcessHandle.of(owner.pid()).map(ProcessHandle::isAlive).orElse(false)) {
			return false;
		}
		if (owner.port() <= 0 || owner.port() > 65535) {
			return false;
		}
		try (Socket probe = new Socket()) {
			probe.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), owner.port()),
				PROBE_TIMEOUT_MS);
			return true;
		}
		catch (IOException e) {
			return false;
		}
	}

	/** Default per-user session directory for this platform. */
	public static Path defaultDir() {
		String override = System.getenv("OPCODEX_SESSION_DIR");
		if (override != null && !override.isBlank()) {
			return Path.of(override);
		}
		String os = System.getProperty("os.name", "").toLowerCase();
		if (os.contains("win")) {
			String local = System.getenv("LOCALAPPDATA");
			Path base = local != null ? Path.of(local)
					: Path.of(System.getProperty("user.home"), "AppData", "Local");
			return base.resolve("Opcodex").resolve("engine");
		}
		String runtime = System.getenv("XDG_RUNTIME_DIR");
		if (runtime != null && !runtime.isBlank()) {
			return Path.of(runtime, "opcodex");
		}
		return Path.of(System.getProperty("user.home"), ".local", "state", "opcodex", "engine");
	}

	private static void writePrivate(Path file, String content) throws IOException {
		Path temp = Files.createTempFile(file.getParent(), ".opcodex", ".tmp");
		try {
			restrictToUser(temp, false);
			Files.writeString(temp, content, StandardCharsets.UTF_8);
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING,
				StandardCopyOption.ATOMIC_MOVE);
		}
		finally {
			Files.deleteIfExists(temp);
		}
		restrictToUser(file, false);
	}

	private static void restrictToUser(Path path, boolean directory) throws IOException {
		PosixFileAttributeView posix =
			Files.getFileAttributeView(path, PosixFileAttributeView.class);
		if (posix != null) {
			EnumSet<PosixFilePermission> perms =
				EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
			if (directory) {
				perms.add(PosixFilePermission.OWNER_EXECUTE);
			}
			posix.setPermissions(perms);
			return;
		}
		AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
		if (acl == null) {
			throw new IOException("Cannot restrict permissions on " + path);
		}
		UserPrincipal user = currentUser(path.getFileSystem().getUserPrincipalLookupService());
		AclEntry.Builder entry = AclEntry.newBuilder()
				.setType(AclEntryType.ALLOW)
				.setPrincipal(user)
				.setPermissions(EnumSet.allOf(AclEntryPermission.class));
		if (directory) {
			entry.setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT);
		}
		acl.setAcl(List.of(entry.build()));
	}

	/**
	 * The account running this process, read from the process token (the account that owns
	 * the user SID) and qualified by its domain. The user.name property can be changed and a
	 * bare name can resolve to a different account (a domain user with a local namesake).
	 */
	private static UserPrincipal currentUser(UserPrincipalLookupService lookup)
			throws IOException {
		String domain;
		String name;
		try {
			com.sun.security.auth.module.NTSystem token = new com.sun.security.auth.module.NTSystem();
			domain = token.getDomain();
			name = token.getName();
		}
		catch (RuntimeException | LinkageError e) {
			throw new IOException("Cannot identify the current Windows user", e);
		}
		if (name == null || name.isBlank()) {
			throw new IOException("Cannot identify the current Windows user");
		}
		return lookup.lookupPrincipalByName(
			domain == null || domain.isBlank() ? name : domain + "\\" + name);
	}
}
