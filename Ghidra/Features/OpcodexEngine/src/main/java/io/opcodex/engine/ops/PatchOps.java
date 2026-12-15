/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.HexFormat;
import java.util.List;

import com.google.gson.*;

import ghidra.app.cmd.disassemble.DisassembleCommand;
import ghidra.app.plugin.assembler.*;
import ghidra.program.model.address.*;
import ghidra.program.model.listing.*;
import ghidra.program.model.mem.*;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.spi.EngineServices;

/**
 * Byte patches and single-instruction assembly. Patched code is cleared and disassembled again
 * at the same instruction starts, so the listing stays code. Every patch is journaled with the
 * bytes before and after and can be reverted.
 */
final class PatchOps {

	static final String PATCH = "memory.patch";
	static final String ASSEMBLE = "instruction.assemble";
	static final int MAX_PATCH = 4096;
	private static final Object ASSEMBLER_LOCK = new Object();

	/** Target {address, length}; value: the bytes as hex. */
	static final Changes.Kind BYTES = new Changes.Kind() {
		@Override
		public JsonElement snapshot(Program program, JsonObject target) throws RpcException {
			Address start = Params.address(program, "address", target.get("address").getAsString());
			return new JsonPrimitive(HexFormat.of()
					.formatHex(readBytes(program, start, target.get("length").getAsInt())));
		}

		@Override
		public void restore(Program program, JsonObject target, JsonElement value)
				throws Exception {
			Address start = Params.address(program, "address", target.get("address").getAsString());
			writeBytes(program, start, HexFormat.of().parseHex(value.getAsString()));
		}
	};

	private PatchOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject patch = FunctionOps.programParam();
		Schemas.property(patch, "address", Schemas.string("First address to write."), true);
		Schemas.property(patch, "hex",
			Schemas.string("Bytes to write as hex, e.g. 90 90 or c3 (up to 4096 bytes)."), true);
		EditOps.revisionParam(patch);

		JsonObject assemble = FunctionOps.programParam();
		Schemas.property(assemble, "address", Schemas.string("Address of the instruction."), true);
		Schemas.property(assemble, "instruction",
			Schemas.string("One instruction in the program's assembly syntax, e.g. MOV EAX,0x7."),
			true);
		EditOps.revisionParam(assemble);

		return List.of(
			new Operation(PATCH,
				"Writes bytes into initialized memory. Code in the range is disassembled again. " +
					"Recorded in history and revertible.",
				OperationClass.WRITE, patch, Schemas.any("New revision and history entry."),
				(ctx, params) -> {
					byte[] bytes = parseHex(Params.requireString(params, "hex"));
					return patchBytes(services, ctx, PATCH, params, bytes, null);
				}),
			new Operation(ASSEMBLE,
				"Assembles one instruction and writes it at an address. Recorded in history and " +
					"revertible.",
				OperationClass.WRITE, assemble, Schemas.any("New revision, history entry, bytes."),
				(ctx, params) -> {
					String text = Params.requireString(params, "instruction").strip();
					return patchBytes(services, ctx, ASSEMBLE, params, null, text);
				}),
			ExportBinary.operation(services));
	}

	/** Writes {@code bytes}, or the assembly of {@code instruction}, at the address. */
	private static JsonObject patchBytes(EngineServices services,
			io.opcodex.engine.session.CallContext ctx, String op, JsonObject params, byte[] bytes,
			String instruction) throws RpcException {
		String addressText = Params.requireString(params, "address");
		byte[][] toWrite = { bytes };
		Changes.Check check = program -> {
			Address start = Params.address(program, "address", addressText);
			if (instruction != null) {
				toWrite[0] = assemble(program, start, instruction);
			}
			requireWritable(program, start, toWrite[0].length);
		};
		Changes.Forward forward = program -> {
			Address start = Params.address(program, "address", addressText);
			JsonObject target = new JsonObject();
			target.addProperty("address", start.toString());
			target.addProperty("length", toWrite[0].length);
			JsonElement before = BYTES.snapshot(program, target);
			writeBytes(program, start, toWrite[0]);
			JsonElement after = BYTES.snapshot(program, target);
			JsonObject extra = new JsonObject();
			extra.addProperty("bytes", after.getAsString());
			String what = instruction != null ? "assemble \"" + instruction + "\"" : "patch";
			return new Changes.Applied(target, before, after, what + " at " + start + ": " +
				before.getAsString() + " → " + after.getAsString(), extra);
		};
		return Changes.apply(services, ctx, op, instruction != null ? "Assemble" : "Patch bytes",
			params, check, forward, null);
	}

	static byte[] parseHex(String text) throws RpcException {
		String compact = text.replaceAll("[\\s,]", "");
		if (compact.startsWith("0x") || compact.startsWith("0X")) {
			compact = compact.substring(2);
		}
		if (compact.isEmpty() || compact.length() % 2 != 0 ||
			!compact.matches("[0-9a-fA-F]+")) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"hex must be whole bytes of hex digits, e.g. 90 90 or c3.");
		}
		if (compact.length() / 2 > MAX_PATCH) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"A patch is at most " + MAX_PATCH + " bytes.");
		}
		return HexFormat.of().parseHex(compact);
	}

	private static byte[] assemble(Program program, Address at, String line) throws RpcException {
		try {
			synchronized (ASSEMBLER_LOCK) {
				return Assemblers.getAssembler(program).assembleLine(at, line);
			}
		}
		catch (AssemblySyntaxException | AssemblySemanticException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"Couldn't assemble \"" + line + "\": " + firstLine(e.getMessage()));
		}
		catch (UnsupportedOperationException e) {
			throw new RpcException(ErrorCode.INVALID_PARAMS,
				"This program's processor has no assembler.");
		}
	}

	private static String firstLine(String message) {
		if (message == null) {
			return "not an instruction for this processor.";
		}
		int newline = message.indexOf('\n');
		return newline < 0 ? message : message.substring(0, newline);
	}

	/** Refuses ranges that leave initialized memory. */
	static void requireWritable(Program program, Address start, long length)
			throws RpcException {
		Memory memory = program.getMemory();
		Address end;
		try {
			end = start.addNoWrap(length - 1);
		}
		catch (AddressOverflowException e) {
			throw Changes.invalid("The range runs past the end of the address space.");
		}
		MemoryBlock block = memory.getBlock(start);
		if (block == null || !block.isInitialized() || !block.contains(end)) {
			throw Changes.invalid("Bytes " + start + "–" + end +
				" aren't all inside one initialized memory block.");
		}
	}

	static byte[] readBytes(Program program, Address start, int length) throws RpcException {
		byte[] bytes = new byte[length];
		try {
			int n = program.getMemory().getBytes(start, bytes);
			if (n != length) {
				throw new MemoryAccessException("short read");
			}
		}
		catch (MemoryAccessException e) {
			throw new RpcException(ErrorCode.NOT_FOUND, "Can't read " + length + " bytes at " +
				start);
		}
		return bytes;
	}

	/**
	 * Writes bytes, first clearing any instructions they overlap and then disassembling again
	 * from the same instruction starts within the cleared range.
	 */
	static void writeBytes(Program program, Address start, byte[] bytes) throws Exception {
		Listing listing = program.getListing();
		Address end = start.add(bytes.length - 1);
		AddressSet cleared = new AddressSet();
		AddressSet starts = new AddressSet();
		Instruction first = listing.getInstructionContaining(start);
		if (first != null) {
			cleared.add(first.getMinAddress(), first.getMaxAddress());
			starts.add(first.getMinAddress());
		}
		for (Instruction ins : listing.getInstructions(new AddressSet(start, end), true)) {
			cleared.add(ins.getMinAddress(), ins.getMaxAddress());
			starts.add(ins.getMinAddress());
		}
		if (!cleared.isEmpty()) {
			listing.clearCodeUnits(cleared.getMinAddress(), cleared.getMaxAddress(), false);
		}
		program.getMemory().setBytes(start, bytes);
		if (!starts.isEmpty()) {
			new DisassembleCommand(starts, cleared, true).applyTo(program);
		}
	}
}
