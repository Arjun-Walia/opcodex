/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.rpc;

import static org.junit.Assert.*;

import java.io.*;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

import org.junit.Before;
import org.junit.Test;

import com.google.gson.*;

import io.opcodex.engine.catalog.*;
import io.opcodex.engine.session.Credential;

public class LineTransportTest {

	private static final String TOKEN = "client-token-abcdefabcdefabcdef";

	private Dispatcher dispatcher;

	@Before
	public void setUp() {
		Catalog catalog = new Catalog();
		catalog.register(new Operation("demo.echo", "Echoes.", OperationClass.READ,
			Schemas.object(), Schemas.object(), (ctx, params) -> new JsonPrimitive("pong")));
		dispatcher = new Dispatcher(catalog,
			Map.of(TOKEN, new Credential(Credential.Kind.CLIENT, TOKEN)), null);
	}

	private static String validCall(int id) {
		return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"demo.echo\",\"auth\":\"" +
			TOKEN + "\"}";
	}

	private static List<JsonObject> lines(ByteArrayOutputStream out) {
		List<JsonObject> parsed = new ArrayList<>();
		for (String line : out.toString(StandardCharsets.UTF_8).split("\n")) {
			if (!line.isEmpty()) {
				parsed.add(JsonParser.parseString(line).getAsJsonObject());
			}
		}
		return parsed;
	}

	@Test
	public void malformedAndOversizedLinesReturnErrorsAndKeepServing() throws Exception {
		StringBuilder input = new StringBuilder("not json\n");
		input.append("a".repeat(LineTransport.MAX_LINE_BYTES + 1)).append('\n');
		input.append(validCall(3)).append('\n');
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		new LineTransport(new ByteArrayInputStream(input.toString().getBytes(StandardCharsets.UTF_8)),
			out, dispatcher).serve();

		List<JsonObject> responses = lines(out);
		assertEquals(3, responses.size());
		assertEquals(Dispatcher.PARSE_ERROR,
			responses.get(0).getAsJsonObject("error").get("code").getAsInt());
		assertEquals(Dispatcher.INVALID_REQUEST,
			responses.get(1).getAsJsonObject("error").get("code").getAsInt());
		assertEquals("pong", responses.get(2).get("result").getAsString());
	}

	@Test
	public void eventsInterleaveWithoutCorruptingLines() throws Exception {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		LineTransport transport =
			new LineTransport(new ByteArrayInputStream(new byte[0]), out, dispatcher);
		ExecutorService pool = Executors.newFixedThreadPool(20);
		List<Future<?>> futures = new ArrayList<>();
		for (int t = 0; t < 20; t++) {
			int thread = t;
			futures.add(pool.submit(() -> {
				for (int i = 0; i < 50; i++) {
					JsonObject event = new JsonObject();
					event.addProperty("jsonrpc", "2.0");
					event.addProperty("method", "event.test");
					event.addProperty("payload", "thread-" + thread + "-" + i + "-" + "x".repeat(200));
					transport.sendEvent(event);
				}
			}));
		}
		for (Future<?> f : futures) {
			f.get(30, TimeUnit.SECONDS);
		}
		pool.shutdown();
		assertEquals(1000, lines(out).size());
	}

	@Test
	public void tcpServerServesOnLoopbackOnly() throws Exception {
		TcpServer server = new TcpServer();
		int port = server.start(dispatcher);
		try {
			assertTrue(server.boundAddress().isLoopbackAddress());
			try (Socket socket = new Socket(java.net.InetAddress.getLoopbackAddress(), port)) {
				socket.setSoTimeout(10_000);
				OutputStream os = socket.getOutputStream();
				os.write((validCall(9) + "\n").getBytes(StandardCharsets.UTF_8));
				os.flush();
				BufferedReader reader = new BufferedReader(
					new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
				JsonObject response = JsonParser.parseString(reader.readLine()).getAsJsonObject();
				assertEquals("pong", response.get("result").getAsString());
			}
		}
		finally {
			server.stop();
		}
	}

	private static JsonObject call(Socket socket, int id) throws IOException {
		socket.setSoTimeout(10_000);
		OutputStream os = socket.getOutputStream();
		os.write((validCall(id) + "\n").getBytes(StandardCharsets.UTF_8));
		os.flush();
		String line = new BufferedReader(
			new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8)).readLine();
		return line == null ? null : JsonParser.parseString(line).getAsJsonObject();
	}

	@Test
	public void idleUnauthenticatedConnectionIsClosedAndFreesItsSlot() throws Exception {
		TcpServer server = new TcpServer(1, java.time.Duration.ofMillis(300));
		int port = server.start(dispatcher);
		java.net.InetAddress loopback = java.net.InetAddress.getLoopbackAddress();
		try (Socket idle = new Socket(loopback, port)) {
			idle.setSoTimeout(10_000);
			assertEquals("The engine closes a connection that never authenticates", -1,
				idle.getInputStream().read());
			JsonObject answer = null;
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			while (answer == null && System.nanoTime() < deadline) {
				try (Socket next = new Socket(loopback, port)) {
					answer = call(next, 5);
				}
				if (answer == null || !answer.has("result")) {
					answer = null;
					Thread.sleep(20);
				}
			}
			assertNotNull("The idle connection's slot is free again", answer);
		}
		finally {
			server.stop();
		}
	}

	@Test
	public void authenticatedConnectionsOutliveTheAuthTimeoutEvenOnLongCalls() throws Exception {
		Catalog catalog = new Catalog();
		catalog.register(new Operation("demo.slow", "Sleeps.", OperationClass.READ,
			Schemas.object(), Schemas.object(), (ctx, params) -> {
				try {
					Thread.sleep(800);
				}
				catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
				return new JsonPrimitive("slept");
			}));
		Dispatcher slow = new Dispatcher(catalog,
			Map.of(TOKEN, new Credential(Credential.Kind.CLIENT, TOKEN)), null);
		TcpServer server = new TcpServer(1, java.time.Duration.ofMillis(300));
		int port = server.start(slow);
		try (Socket socket = new Socket(java.net.InetAddress.getLoopbackAddress(), port)) {
			socket.setSoTimeout(10_000);
			OutputStream os = socket.getOutputStream();
			BufferedReader reader = new BufferedReader(
				new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			for (int id = 1; id <= 2; id++) {
				os.write(("{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"demo.slow\"," +
					"\"auth\":\"" + TOKEN + "\"}\n").getBytes(StandardCharsets.UTF_8));
				os.flush();
				String line = reader.readLine();
				assertNotNull("call " + id + " got no answer", line);
				assertEquals("slept", JsonParser.parseString(line).getAsJsonObject()
						.get("result").getAsString());
			}
		}
		finally {
			server.stop();
		}
	}

	@Test
	public void requestsWithAWrongTokenDoNotKeepAConnectionOpen() throws Exception {
		TcpServer server = new TcpServer(1, java.time.Duration.ofMillis(300));
		int port = server.start(dispatcher);
		try (Socket socket = new Socket(java.net.InetAddress.getLoopbackAddress(), port)) {
			socket.setSoTimeout(10_000);
			OutputStream os = socket.getOutputStream();
			os.write(("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"demo.echo\",\"auth\":\"nope\"}\n")
					.getBytes(StandardCharsets.UTF_8));
			os.flush();
			BufferedReader reader = new BufferedReader(
				new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
			assertTrue(reader.readLine().contains("UNAUTHORIZED"));
			assertNull("closed after the auth timeout", reader.readLine());
		}
		finally {
			server.stop();
		}
	}

	@Test
	public void tcpServerRefusesConnectionsPastItsLimit() throws Exception {
		TcpServer server = new TcpServer(2);
		int port = server.start(dispatcher);
		java.net.InetAddress loopback = java.net.InetAddress.getLoopbackAddress();
		try (Socket first = new Socket(loopback, port); Socket second = new Socket(loopback, port)) {
			assertEquals("pong", call(first, 1).get("result").getAsString());
			assertEquals("pong", call(second, 2).get("result").getAsString());
			try (Socket third = new Socket(loopback, port)) {
				third.setSoTimeout(10_000);
				BufferedReader reader = new BufferedReader(
					new InputStreamReader(third.getInputStream(), StandardCharsets.UTF_8));
				JsonObject refused = JsonParser.parseString(reader.readLine()).getAsJsonObject();
				assertEquals("CONFLICT", refused.getAsJsonObject("error")
						.getAsJsonObject("data").get("code").getAsString());
				assertNull(reader.readLine());
			}
			first.close();
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			JsonObject answer = null;
			while (answer == null && System.nanoTime() < deadline) {
				try (Socket again = new Socket(loopback, port)) {
					answer = call(again, 4);
				}
				if (answer == null || !answer.has("result")) {
					answer = null;
					Thread.sleep(20);
				}
			}
			assertNotNull("A slot frees up when a client disconnects", answer);
		}
		finally {
			server.stop();
		}
	}
}
