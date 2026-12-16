/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import static io.opcodex.engine.scan.Asm.*;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

import ghidra.program.database.ProgramBuilder;
import ghidra.program.model.data.*;

/**
 * Builds small x86-64 programs with real call instructions to stub library functions that
 * have prototypes, so the decompiler sees each call and its arguments as in a real binary.
 */
final class ScanPrograms {

	static final long TEXT = 0x100000;
	static final long STUBS = 0x101000;
	static final long RODATA = 0x110000;

	private final ProgramBuilder builder;
	private final Map<String, Long> stubs = new HashMap<>();
	private final Map<String, Long> strings = new HashMap<>();
	private long nextStub = STUBS;
	private long nextString = RODATA;
	private long nextCode = TEXT;

	ScanPrograms(String name, Object consumer) throws Exception {
		builder = new ProgramBuilder(name, ProgramBuilder._X64, "gcc", consumer);
		builder.createMemory(".text", "0x100000", 0x4000);
		builder.createMemory(".rodata", "0x110000", 0x1000);
	}

	ProgramBuilder builder() {
		return builder;
	}

	private static String hex(long address) {
		return "0x" + Long.toHexString(address);
	}

	/** A library function stub (just ret) with a prototype of pointer/integer arguments. */
	long stub(String name, int params) throws Exception {
		Long existing = stubs.get(name);
		if (existing != null) {
			return existing;
		}
		long address = nextStub;
		nextStub += 0x10;
		builder.setBytes(hex(address), "c3");
		DataType[] types = new DataType[params];
		for (int i = 0; i < params; i++) {
			types[i] = new PointerDataType(VoidDataType.dataType);
		}
		builder.createEmptyFunction(name, null, "__stdcall", hex(address), 1,
			new PointerDataType(VoidDataType.dataType), types);
		stubs.put(name, address);
		return address;
	}

	long string(String text) throws Exception {
		Long existing = strings.get(text);
		if (existing != null) {
			return existing;
		}
		long address = nextString;
		builder.createString(hex(address), text, StandardCharsets.US_ASCII, true,
			StringDataType.dataType);
		nextString += (text.length() + 16) & ~0xf;
		strings.put(text, address);
		return address;
	}

	void bytes(long address, String hexBytes) throws Exception {
		builder.setBytes(hex(address), hexBytes);
	}

	/** Places code at the next free address, disassembles it and makes it a function. */
	String function(String name, java.util.function.Function<Asm, Asm> body) throws Exception {
		long address = nextCode;
		byte[] code = body.apply(new Asm(address)).bytes();
		nextCode += (code.length + 0x40) & ~0xf;
		builder.setBytes(hex(address), code, true);
		var function = builder.createFunction(hex(address));
		builder.tx(() -> function.setName(name,
			ghidra.program.model.symbol.SourceType.USER_DEFINED));
		return function.getEntryPoint().toString();
	}

	static Asm seq(Asm asm, int[]... parts) {
		for (int[] part : parts) {
			asm.raw(part);
		}
		return asm;
	}

	/** gets/strcpy/system/scanf calls, safe and unsafe. */
	void dangerousCalls() throws Exception {
		long strcpy = stub("strcpy", 2);
		long system = stub("system", 1);
		long scanf = stub("scanf", 2);
		long ls = string("ls -l");
		long unbounded = string("%s");
		long bounded = string("%10s");
		function("dangerous", a -> {
			seq(a, PUSH_RBX, MOV_RBX_RDI).call(strcpy);
			seq(a, MOV_RDI_RBX).call(system);
			a.lea("rdi", ls).call(system);
			a.lea("rdi", unbounded);
			seq(a, MOV_RSI_RBX).call(scanf);
			a.lea("rdi", bounded);
			return seq(a, MOV_RSI_RBX).call(scanf).raw(POP_RBX).ret();
		});
	}

	void formatStrings() throws Exception {
		long printf = stub("printf", 1);
		long fprintf = stub("fprintf", 2);
		long hello = string("hello %d");
		function("formats", a -> {
			seq(a, PUSH_RBX, MOV_RBX_RDI).call(printf);
			a.lea("rdi", hello).call(printf);
			return seq(a, MOV_RSI_RBX).call(fprintf).raw(POP_RBX).ret();
		});
	}

	/** warn(fmt, ...) takes its format first: a constant format with a data argument is fine. */
	void warnCalls() throws Exception {
		long warn = stub("warn", 2);
		long message = string("cannot open %s");
		function("warns", a -> {
			seq(a, PUSH_RBX, MOV_RBX_RDI);
			a.lea("rdi", message);
			seq(a, MOV_RSI_RBX).call(warn);
			return seq(a, MOV_RDI_RBX).call(warn).raw(POP_RBX).ret();
		});
	}

	void allocations() throws Exception {
		long malloc = stub("malloc", 1);
		function("alloc_unchecked", a -> {
			seq(a, IMUL_RDI_RSI).call(malloc);
			return a.imm32(MOV_EDI_IMM, 0x40).call(malloc).ret();
		});
		function("alloc_checked", a -> {
			// cmp rsi, 0x10; ja done; imul rdi, rsi; call malloc; done: ret
			seq(a, CMP_RSI_10).raw(JA_REL8, 9);
			return seq(a, IMUL_RDI_RSI).call(malloc).ret();
		});
	}

	void copies() throws Exception {
		long memcpy = stub("memcpy", 3);
		function("copy_sizes", a -> a.call(memcpy).imm32(MOV_EDX_IMM, 0x10).call(memcpy).ret());
		function("copy_checked", a -> seq(a, CMP_RDX_40).raw(JA_REL8, 5).call(memcpy).ret());
	}

	void secrets() throws Exception {
		string("-----BEGIN RSA PRIVATE KEY-----");
		string("AKIAIOSFODNN7EXAMPLE");
		string("password=hunter2secret");
		string("x7Gq2LmP9vT4zR8wK3nB6yH1cF5dJ0sA");
		string("Hello, world! This is fine.");
		string("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdef");
	}

	void cryptoConstants() throws Exception {
		function("md5_round", a -> a.imm32(MOV_EAX_IMM, 0xd76aa478L)
				.imm32(ADD_EAX_IMM, 0xe8c7b756L)
				.ret());
		function("one_constant", a -> a.imm32(MOV_EAX_IMM, 0x67452301L).ret());
		bytes(0x110800, "0e 04 0d 01 02 0f 0b 08 03 0a 06 0c 05 09 00 07");
	}

	void inputLengths() throws Exception {
		long recv = stub("recv", 4);
		long memcpy = stub("memcpy", 3);
		function("handle_packet", a -> {
			seq(a, PUSH_RBX, MOV_RBX_RSI).call(recv);
			seq(a, MOV_RDX_LOAD_RBX, MOV_RDI_RBX, MOV_RSI_RBX).call(memcpy);
			return a.raw(POP_RBX).ret();
		});
		function("handle_checked", a -> {
			seq(a, PUSH_RBX, MOV_RBX_RSI).call(recv);
			seq(a, MOV_RDX_LOAD_RBX, CMP_RDX_40).raw(JA_REL8, 11);
			seq(a, MOV_RDI_RBX, MOV_RSI_RBX).call(memcpy);
			return a.raw(POP_RBX).ret();
		});
	}
}
