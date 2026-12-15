/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.rpc;

import java.io.IOException;
import java.io.OutputStream;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import ghidra.util.Msg;

/**
 * Accepts loopback connections and serves each one with its own {@link LineTransport}, up to a
 * fixed number at once. A connection past the limit gets one error line and is closed.
 */
public final class TcpServer {

	/** Simultaneous clients: the desktop, a few terminals and agent servers. */
	public static final int DEFAULT_MAX_CLIENTS = 32;

	private static final String TOO_MANY = "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":" +
		"{\"code\":-32000,\"message\":\"The engine has too many connections. Close another " +
		"client and try again.\",\"data\":{\"code\":\"CONFLICT\"}}}\n";

	private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
	private final int maxClients;
	private volatile ServerSocket server;

	public TcpServer() {
		this(DEFAULT_MAX_CLIENTS);
	}

	public TcpServer(int maxClients) {
		if (maxClients < 1) {
			throw new IllegalArgumentException("maxClients must be at least 1");
		}
		this.maxClients = maxClients;
	}

	/** Binds 127.0.0.1 on a random free port and starts accepting; returns the port. */
	public synchronized int start(Dispatcher dispatcher) throws IOException {
		if (server != null) {
			throw new IllegalStateException("Already started");
		}
		ServerSocket socket = new ServerSocket(0, 16, InetAddress.getLoopbackAddress());
		server = socket;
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
				Thread worker = new Thread(() -> serve(client, dispatcher), "opcodex-engine-client");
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

	private void serve(Socket client, Dispatcher dispatcher) {
		try {
			new LineTransport(client.getInputStream(), client.getOutputStream(), dispatcher).serve();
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
