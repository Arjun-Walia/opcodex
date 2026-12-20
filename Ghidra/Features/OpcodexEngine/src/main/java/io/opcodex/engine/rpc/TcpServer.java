/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.rpc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import ghidra.util.Msg;

/**
 * Accepts loopback connections and serves each one with its own {@link LineTransport}, up to a
 * fixed number at once. A connection past the limit gets one error line and is closed.
 * <p>
 * A new connection must send an authenticated request within a short time, or it is closed
 * and its slot freed, so idle local sockets can't use up the limit. Once a client has
 * authenticated there is no time limit, so long calls and quiet sessions are fine.
 */
public final class TcpServer {

	/** Simultaneous clients: the desktop, a few terminals and agent servers. */
	public static final int DEFAULT_MAX_CLIENTS = 32;

	/** How long a new connection has to send its first authenticated request. */
	public static final Duration DEFAULT_AUTH_TIMEOUT = Duration.ofSeconds(10);

	private static final String TOO_MANY = "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":" +
		"{\"code\":-32000,\"message\":\"The engine has too many connections. Close another " +
		"client and try again.\",\"data\":{\"code\":\"CONFLICT\"}}}\n";

	private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
	private final int maxClients;
	private final Duration authTimeout;
	private volatile ServerSocket server;
	private volatile ScheduledExecutorService watchdog;

	public TcpServer() {
		this(DEFAULT_MAX_CLIENTS);
	}

	public TcpServer(int maxClients) {
		this(maxClients, DEFAULT_AUTH_TIMEOUT);
	}

	public TcpServer(int maxClients, Duration authTimeout) {
		if (maxClients < 1) {
			throw new IllegalArgumentException("maxClients must be at least 1");
		}
		if (authTimeout == null || authTimeout.isNegative() || authTimeout.isZero()) {
			throw new IllegalArgumentException("authTimeout must be positive");
		}
		this.maxClients = maxClients;
		this.authTimeout = authTimeout;
	}

	/** Binds 127.0.0.1 on a random free port and starts accepting; returns the port. */
	public synchronized int start(Dispatcher dispatcher) throws IOException {
		if (server != null) {
			throw new IllegalStateException("Already started");
		}
		ServerSocket socket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
		server = socket;
		watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "opcodex-engine-auth-timeout");
			t.setDaemon(true);
			return t;
		});
		Thread acceptor = new Thread(() -> acceptLoop(socket, dispatcher), "opcodex-engine-accept");
		acceptor.setDaemon(true);
		acceptor.start();
		return socket.getLocalPort();
	}

	public InetAddress boundAddress() {
		return server.getInetAddress();
	}

	public synchronized void stop() {
		ServerSocket socket = server;
		server = null;
		closeQuietly(socket);
		if (watchdog != null) {
			watchdog.shutdownNow();
			watchdog = null;
		}
		clients.forEach(TcpServer::closeQuietly);
		clients.clear();
	}

	private void acceptLoop(ServerSocket socket, Dispatcher dispatcher) {
		while (!socket.isClosed()) {
			try {
				Socket client = socket.accept();
				if (!client.getInetAddress().isLoopbackAddress()) {
					closeQuietly(client);
					continue;
				}
				if (!admit(client)) {
					refuse(client);
					continue;
				}
				Runnable onAuthenticated = closeUnlessAuthenticated(client);
				Thread worker = new Thread(() -> serve(client, dispatcher, onAuthenticated),
					"opcodex-engine-client");
				worker.setDaemon(true);
				worker.start();
			}
			catch (IOException e) {
				if (!socket.isClosed()) {
					Msg.warn(this, "Engine accept failed: " + e.getMessage());
				}
			}
		}
	}

	private synchronized boolean admit(Socket client) {
		if (clients.size() >= maxClients) {
			return false;
		}
		clients.add(client);
		return true;
	}

	private static void refuse(Socket client) {
		try {
			client.setSoTimeout(1000);
			OutputStream out = client.getOutputStream();
			out.write(TOO_MANY.getBytes(StandardCharsets.UTF_8));
			out.flush();
			client.shutdownOutput();
		}
		catch (IOException e) {
			Msg.debug(TcpServer.class, "Couldn't tell a refused client: " + e.getMessage());
		}
		finally {
			closeQuietly(client);
		}
	}

	/**
	 * Closes the connection if it hasn't authenticated by the deadline; closing it ends its
	 * worker, which frees the slot. Returns what to run when the client authenticates.
	 */
	private Runnable closeUnlessAuthenticated(Socket client) {
		AtomicBoolean decided = new AtomicBoolean();
		ScheduledFuture<?> deadline = schedule(() -> {
			if (decided.compareAndSet(false, true)) {
				Msg.debug(TcpServer.class, "Closing a connection that never authenticated.");
				closeQuietly(client);
			}
		});
		if (deadline == null) {
			closeQuietly(client); // The server is stopping.
		}
		return () -> {
			if (decided.compareAndSet(false, true) && deadline != null) {
				deadline.cancel(false);
			}
		};
	}

	/** Schedules a task after the auth timeout; null once the server has stopped. */
	private ScheduledFuture<?> schedule(Runnable task) {
		ScheduledExecutorService timer = watchdog;
		if (timer == null) {
			return null;
		}
		try {
			return timer.schedule(task, authTimeout.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (RejectedExecutionException stopped) {
			return null;
		}
	}

	private void serve(Socket client, Dispatcher dispatcher, Runnable onAuthenticated) {
		try {
			new LineTransport(client.getInputStream(), client.getOutputStream(), dispatcher,
				onAuthenticated).serve();
		}
		catch (IOException e) {
			Msg.debug(this, "Client connection ended: " + e.getMessage());
		}
		finally {
			clients.remove(client);
			closeQuietly(client);
		}
	}

	private static void closeQuietly(AutoCloseable closeable) {
		if (closeable == null) {
			return;
		}
		try {
			closeable.close();
		}
		catch (Exception e) {
			Msg.debug(TcpServer.class, "Close failed: " + e.getMessage());
		}
	}
}
