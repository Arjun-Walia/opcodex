/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import com.google.gson.*;

import ghidra.app.cmd.disassemble.DisassembleCommand;
import ghidra.program.model.address.*;
import ghidra.program.model.data.DataType;
import ghidra.program.model.listing.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;

/**
 * The defined code units in an address range: instructions and data with their types. Used to
 * journal and revert code.define, data.define and listing.clear.
 */
final class ListingSnapshot {

	/** The largest range one listing edit may cover, so snapshots stay small. */
	static final long MAX_RANGE = 1 << 20;

	/**
	 * Target {start, end}, or {ranges: [{start, end}, ...]} for edits that touch separate
	 * ranges; value: an array of {address, kind, length, type?}.
	 */
	static final Changes.Kind KIND = new Changes.Kind() {
		@Override
		public JsonElement snapshot(Program program, JsonObject target) throws RpcException {
			return take(program, addresses(program, target));
		}

		@Override
		public void restore(Program program, JsonObject target, JsonElement value)
				throws Exception {
			ListingSnapshot.restore(program, addresses(program, target), value.getAsJsonArray());
		}
	};

	private ListingSnapshot() {
	}

	static JsonObject target(Address start, Address end) {
		JsonObject target = new JsonObject();
		target.addProperty("start", start.toString());
		target.addProperty("end", end.toString());
		return target;
	}

	/** A target covering each range of a set, and nothing between them. */
	static JsonObject target(AddressSetView set) {
		JsonArray ranges = new JsonArray();
		for (AddressRange range : set) {
			ranges.add(target(range.getMinAddress(), range.getMaxAddress()));
		}
		JsonObject target = new JsonObject();
		target.add("ranges", ranges);
		return target;
	}

	/** The addresses a target covers, in either form. */
	static AddressSetView addresses(Program program, JsonObject target) throws RpcException {
		if (!target.has("ranges")) {
			return new AddressSet(start(program, target), end(program, target));
		}
		AddressSet set = new AddressSet();
		for (JsonElement range : target.getAsJsonArray("ranges")) {
			set.add(start(program, range.getAsJsonObject()), end(program, range.getAsJsonObject()));
		}
		return set;
	}

	static Address start(Program program, JsonObject target) throws RpcException {
		return Params.address(program, "start", target.get("start").getAsString());
	}

	static Address end(Program program, JsonObject target) throws RpcException {
		return Params.address(program, "end", target.get("end").getAsString());
	}

	/** Widens a range so that it starts and ends on code unit boundaries. */
	static AddressRange widen(Program program, Address start, Address end) throws RpcException {
		if (end.compareTo(start) < 0 ||
			!start.getAddressSpace().equals(end.getAddressSpace())) {
			throw Changes.invalid("end must not be before the start address.");
		}
		Listing listing = program.getListing();
		CodeUnit first = listing.getCodeUnitContaining(start);
		CodeUnit last = listing.getCodeUnitContaining(end);
		Address from = first == null ? start : first.getMinAddress();
		Address to = last == null ? end : last.getMaxAddress();
		if (to.subtract(from) >= MAX_RANGE) {
			throw Changes.invalid("A listing edit covers at most 1 MiB.");
		}
		return new AddressRangeImpl(from, to);
	}

	static JsonArray take(Program program, Address start, Address end) {
		return take(program, new AddressSet(start, end));
	}

	static JsonArray take(Program program, AddressSetView addresses) {
		JsonArray units = new JsonArray();
		for (CodeUnit unit : program.getListing().getCodeUnits(addresses, true)) {
			JsonObject item = new JsonObject();
			if (unit instanceof Instruction) {
				item.addProperty("kind", "instruction");
			}
			else if (unit instanceof Data data && data.isDefined()) {
				item.addProperty("kind", "data");
				item.addProperty("type", data.getDataType().getPathName());
			}
			else {
				continue;
			}
			item.addProperty("address", unit.getMinAddress().toString());
			item.addProperty("length", unit.getLength());
			units.add(item);
		}
		return units;
	}

	/** Counts the instructions and data in a snapshot. */
	static int count(JsonElement snapshot) {
		return snapshot.getAsJsonArray().size();
	}

	static void restore(Program program, AddressSetView addresses, JsonArray units)
			throws Exception {
		Listing listing = program.getListing();
		for (AddressRange range : addresses) {
			listing.clearCodeUnits(range.getMinAddress(), range.getMaxAddress(), false);
		}
		AddressSet starts = new AddressSet();
		AddressSet body = new AddressSet();
		for (JsonElement element : units) {
			JsonObject unit = element.getAsJsonObject();
			Address at = Params.address(program, "address", unit.get("address").getAsString());
			int length = unit.get("length").getAsInt();
			if (unit.get("kind").getAsString().equals("instruction")) {
				starts.add(at);
				body.add(at, at.add(length - 1));
				continue;
			}
			DataType type = TypeResolver.resolve(program, unit.get("type").getAsString());
			listing.createData(at, type, length);
		}
		if (!starts.isEmpty()) {
			DisassembleCommand cmd = new DisassembleCommand(starts, body, false);
			if (!cmd.applyTo(program)) {
				throw new RpcException(ErrorCode.ENGINE_ERROR,
					"Couldn't disassemble again: " + cmd.getStatusMsg());
			}
		}
	}
}
