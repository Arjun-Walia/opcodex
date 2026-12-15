/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.io.ByteArrayOutputStream;

/** A tiny x86-64 assembler for the handful of instructions the scan tests need. */
final class Asm {

	private final ByteArrayOutputStream out = new ByteArrayOutputStream();
	private final long start;

	Asm(long start) {
		this.start = start;
	}

	long pc() {
		return start + out.size();
	}

	Asm raw(int... bytes) {
		for (int b : bytes) {
			out.write(b);
		}
		return this;
	}

	/** lea reg, [rip + (target - next)] */
	Asm lea(String reg, long target) {
		int modrm = switch (reg) {
			case "rdi" -> 0x3D;
			case "rsi" -> 0x35;
			case "rdx" -> 0x15;
			case "rcx" -> 0x0D;
			default -> throw new IllegalArgumentException(reg);
		};
		raw(0x48, 0x8D, modrm);
		return rel32(target);
	}

	Asm call(long target) {
		raw(0xE8);
		return rel32(target);
	}

	/** One-byte opcode followed by a 32-bit immediate, such as mov edi, imm32 (0xBF). */
	Asm imm32(int opcode, long value) {
		raw(opcode);
		return le32((int) value);
	}

	Asm ret() {
		return raw(0xC3);
	}

	private Asm rel32(long target) {
		long next = pc() + 4;
		return le32((int) (target - next));
	}

	private Asm le32(int value) {
		return raw(value & 0xff, (value >>> 8) & 0xff, (value >>> 16) & 0xff, (value >>> 24) & 0xff);
	}

	byte[] bytes() {
		return out.toByteArray();
	}

	// Register moves and arithmetic used by the tests (REX.W encodings).
	static final int[] PUSH_RBX = { 0x53 };
	static final int[] POP_RBX = { 0x5B };
	static final int[] MOV_RBX_RDI = { 0x48, 0x89, 0xFB };
	static final int[] MOV_RBX_RSI = { 0x48, 0x89, 0xF3 };
	static final int[] MOV_RDI_RBX = { 0x48, 0x89, 0xDF };
	static final int[] MOV_RSI_RBX = { 0x48, 0x89, 0xDE };
	static final int[] MOV_RDX_LOAD_RBX = { 0x48, 0x8B, 0x13 };
	static final int[] IMUL_RDI_RSI = { 0x48, 0x0F, 0xAF, 0xFE };
	static final int[] CMP_RSI_10 = { 0x48, 0x83, 0xFE, 0x10 };
	static final int[] CMP_RDX_40 = { 0x48, 0x83, 0xFA, 0x40 };
	static final int MOV_EDI_IMM = 0xBF;
	static final int MOV_EDX_IMM = 0xBA;
	static final int MOV_EAX_IMM = 0xB8;
	static final int ADD_EAX_IMM = 0x05;
	static final int JA_REL8 = 0x77;
}
