/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.scan;

import java.util.*;

import ghidra.program.model.address.Address;
import ghidra.program.model.listing.Data;
import ghidra.program.model.listing.Program;
import ghidra.program.model.mem.MemoryAccessException;
import ghidra.program.model.pcode.*;

/** Questions the detectors ask about high p-code values. */
final class PcodeFacts {

	private static final int MAX_DEPTH = 12;
	private static final int MAX_SLICE_OPS = 128;
	private static final int MAX_STRING = 512;
	private static final Set<Integer> PASS_THROUGH = Set.of(PcodeOp.COPY, PcodeOp.CAST,
		PcodeOp.INT_ZEXT, PcodeOp.INT_SEXT);
	private static final Set<Integer> COMPARES = Set.of(PcodeOp.INT_LESS, PcodeOp.INT_LESSEQUAL,
		PcodeOp.INT_SLESS, PcodeOp.INT_SLESSEQUAL, PcodeOp.INT_EQUAL, PcodeOp.INT_NOTEQUAL,
		PcodeOp.INT_CARRY, PcodeOp.INT_SCARRY);

	private PcodeFacts() {
	}

	/** The constant a value always has, looking through copies, casts and {@code &DAT_x}. */
	static OptionalLong constant(Varnode value) {
		Varnode v = value;
		for (int depth = 0; v != null && depth < MAX_DEPTH; depth++) {
			if (v.isConstant()) {
				return OptionalLong.of(v.getOffset());
			}
			PcodeOp def = v.getDef();
			if (def == null) {
				return OptionalLong.empty();
			}
			int code = def.getOpcode();
			if (PASS_THROUGH.contains(code)) {
				v = def.getInput(0);
			}
			else if ((code == PcodeOp.PTRSUB || code == PcodeOp.INT_ADD) &&
				def.getInput(0).isConstant() && def.getInput(1).isConstant()) {
				return OptionalLong.of(def.getInput(0).getOffset() + def.getInput(1).getOffset());
			}
			else {
				return OptionalLong.empty();
			}
		}
		return OptionalLong.empty();
	}

	static boolean isConstant(Varnode value) {
		return constant(value).isPresent();
	}

	/** The string a constant pointer argument points at, or null. */
	static String stringAt(Program program, Varnode pointer) {
		OptionalLong offset = constant(pointer);
		if (offset.isEmpty()) {
			return null;
		}
		Address address;
		try {
			address = program.getAddressFactory().getDefaultAddressSpace().getAddress(offset.getAsLong());
		}
		catch (ghidra.program.model.address.AddressOutOfBoundsException e) {
			return null;
		}
		Data data = program.getListing().getDataAt(address);
		if (data != null && data.getValue() instanceof String text) {
			return text;
		}
		return cString(program, address);
	}

	private static String cString(Program program, Address address) {
		if (!program.getMemory().contains(address)) {
			return null;
		}
		StringBuilder out = new StringBuilder();
		try {
			for (int i = 0; i < MAX_STRING; i++) {
				byte b = program.getMemory().getByte(address.add(i));
				if (b == 0) {
					return out.toString();
				}
				if (b < 0x20 && b != '\n' && b != '\r' && b != '\t') {
					return null;
				}
				out.append((char) (b & 0xff));
			}
		}
		catch (MemoryAccessException | ghidra.program.model.address.AddressOutOfBoundsException e) {
			return null;
		}
		return null;
	}

	/** The arithmetic op (one of {@code opcodes}) that computes a value from a non-constant. */
	static PcodeOp arithmetic(Varnode value, Set<Integer> opcodes) {
		Varnode v = value;
		for (int depth = 0; v != null && depth < MAX_DEPTH; depth++) {
			PcodeOp def = v.getDef();
			if (def == null) {
				return null;
			}
			if (PASS_THROUGH.contains(def.getOpcode())) {
				v = def.getInput(0);
				continue;
			}
			if (!opcodes.contains(def.getOpcode())) {
				return null;
			}
			for (Varnode input : def.getInputs()) {
				if (!isConstant(input)) {
					return def;
				}
			}
			return null;
		}
		return null;
	}

	/** The ops a value is computed from, nearest first. */
	static List<PcodeOp> slice(Varnode value) {
		List<PcodeOp> ops = new ArrayList<>();
		Set<PcodeOp> seen = new HashSet<>();
		Deque<Varnode> work = new ArrayDeque<>(List.of(value));
		while (!work.isEmpty() && ops.size() < MAX_SLICE_OPS) {
			PcodeOp def = work.removeFirst().getDef();
			if (def == null || !seen.add(def)) {
				continue;
			}
			ops.add(def);
			if (def.getOpcode() == PcodeOp.CALL || def.getOpcode() == PcodeOp.CALLIND) {
				continue; // A call result: don't walk into the arguments.
			}
			for (Varnode input : def.getInputs()) {
				if (!input.isConstant()) {
					work.addLast(input);
				}
			}
		}
		return ops;
	}

	/** True when a value, or a value it is computed from, is compared anywhere in the function. */
	static boolean isCompared(HighFunction function, Varnode value) {
		Set<Varnode> values = new HashSet<>();
		Set<HighVariable> variables = new HashSet<>();
		values.add(value);
		for (PcodeOp op : slice(value)) {
			values.addAll(Arrays.asList(op.getInputs()));
		}
		for (Varnode v : values) {
			if (v.getHigh() != null && !v.isConstant()) {
				variables.add(v.getHigh());
			}
		}
		Iterator<PcodeOpAST> ops = function.getPcodeOps();
		while (ops.hasNext()) {
			PcodeOpAST op = ops.next();
			if (!COMPARES.contains(op.getOpcode())) {
				continue;
			}
			for (Varnode input : op.getInputs()) {
				if (values.contains(input) ||
					input.getHigh() != null && variables.contains(input.getHigh())) {
					return true;
				}
			}
		}
		return false;
	}

	/** True when a value comes from memory or from a call's result. */
	static boolean comesFromInput(Varnode value) {
		for (PcodeOp op : slice(value)) {
			int code = op.getOpcode();
			if (code == PcodeOp.LOAD || code == PcodeOp.CALL || code == PcodeOp.CALLIND) {
				return true;
			}
		}
		return value.isInput() && value.isAddrTied();
	}

	/** A short, readable account of where a value comes from. */
	static String describe(Varnode value) {
		OptionalLong constant = constant(value);
		if (constant.isPresent()) {
			return "constant 0x" + Long.toHexString(constant.getAsLong());
		}
		String name = value.getHigh() == null ? null : value.getHigh().getName();
		PcodeOp def = value.getDef();
		String computed = def == null ? (value.isInput() ? "function input" : "unknown")
				: "computed by " + def.getMnemonic();
		return (name == null || name.isBlank() ? "" : name + ", ") + computed;
	}

	/** The op as text, clipped for evidence. */
	static String text(PcodeOp op) {
		String text = op.toString();
		return text.length() <= 300 ? text : text.substring(0, 300) + "…";
	}
}
