/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.List;

import com.google.gson.*;

import ghidra.app.cmd.disassemble.DisassembleCommand;
import ghidra.program.model.address.*;
import ghidra.program.model.data.DataType;
import ghidra.program.model.listing.*;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;

/** Defining code and data, and clearing the listing. Journaled and revertible. */
final class ListingOps {

	static final String CODE = "code.define";
	static final String DATA = "data.define";
	static final String CLEAR = "listing.clear";

	private ListingOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject code = FunctionOps.programParam();
		Schemas.property(code, "address", Schemas.string("Where to start disassembling."), true);
		Schemas.property(code, "followFlow",
			Schemas.bool("Follow jumps and fall-through (default true)."), false);
		EditOps.revisionParam(code);

		JsonObject data = FunctionOps.programParam();
		Schemas.property(data, "address", Schemas.string("Where to place the data."), true);
		Schemas.property(data, "type",
			Schemas.string("Data type, e.g. dword, char[16], MyStruct, /geo/Point *."), true);
		Schemas.property(data, "length",
			Schemas.integer("Length for variable-length types such as strings.", 1, 1 << 20), false);
		Schemas.property(data, "replace",
			Schemas.bool("Clear code or data already there (default false: refuse)."), false);
		EditOps.revisionParam(data);

		JsonObject clear = FunctionOps.programParam();
		Schemas.property(clear, "address", Schemas.string("First address to clear."), true);
		Schemas.property(clear, "end",
			Schemas.string("Last address to clear (default: the end of the unit at address)."),
			false);
		EditOps.revisionParam(clear);

		return List.of(
			new Operation(CODE,
				"Disassembles at an address, following flow by default. Recorded in history and " +
					"revertible.",
				OperationClass.WRITE, code, Schemas.any("New revision, entry, instructions."),
				(ctx, params) -> defineCode(services, ctx, params)),
			new Operation(DATA,
				"Applies a data type at an address. Recorded in history and revertible.",
				OperationClass.WRITE, data, Schemas.any("New revision and history entry."),
				(ctx, params) -> defineData(services, ctx, DATA, params)),
			new Operation(CLEAR,
				"Clears instructions and data in a range back to undefined bytes. Recorded in " +
					"history and revertible.",
				OperationClass.WRITE, clear, Schemas.any("New revision, entry, cleared count."),
				(ctx, params) -> clear(services, ctx, params)));
	}

	private static JsonObject defineCode(EngineServices services, CallContext ctx,
			JsonObject params) throws RpcException {
		String addressText = Params.requireString(params, "address");
		boolean follow = !params.has("followFlow") || params.get("followFlow").getAsBoolean();
		Changes.Check check = program -> {
			Address at = Params.address(program, "address", addressText);
			PatchOps.requireWritable(program, at, 1);
			CodeUnit unit = program.getListing().getCodeUnitContaining(at);
			if (unit instanceof Instruction || unit instanceof Data d && d.isDefined()) {
				throw new RpcException(ErrorCode.CONFLICT, at + " is already " +
					(unit instanceof Instruction ? "code" : "data") + ". Clear it first.");
			}
		};
		Changes.Forward forward = program -> {
			Address at = Params.address(program, "address", addressText);
			DisassembleCommand cmd = new DisassembleCommand(at, null, follow);
			cmd.applyTo(program);
			AddressSet made = cmd.getDisassembledAddressSet();
			if (made == null || made.isEmpty()) {
				throw Changes.invalid("No instruction could be decoded at " + at + ".");
			}
			// Journal only the ranges it disassembled: following flow can jump far, and the
			// units between those ranges aren't part of this edit.
			JsonObject target = ListingSnapshot.target(made);
			JsonArray after = ListingSnapshot.take(program, made);
			// Disassembly only fills undefined bytes, so any unit it didn't make was there
			// before, unchanged.
			JsonArray before = new JsonArray();
			int instructions = 0;
			for (JsonElement unit : after) {
				Address unitAt = program.getAddressFactory()
						.getAddress(unit.getAsJsonObject().get("address").getAsString());
				if (made.contains(unitAt)) {
					instructions++;
				}
				else {
					before.add(unit);
				}
			}
			JsonObject extra = new JsonObject();
			extra.addProperty("instructions", instructions);
			return new Changes.Applied(target, before, after,
				"define code at " + at + " (" + instructions + " instructions)", extra);
		};
		return Changes.apply(services, ctx, CODE, "Define code", params, check, forward, null);
	}

	/** Applies a type at an address; also used by variable.retype for globals. */
	static JsonObject defineData(EngineServices services, CallContext ctx, String op,
			JsonObject params) throws RpcException {
		String addressText = Params.requireString(params, "address");
		String typeText = Params.requireString(params, "type");
		boolean replace = op.equals(DATA)
				? params.has("replace") && params.get("replace").getAsBoolean()
				: true;
		Integer length = params.has("length") ? params.get("length").getAsInt() : null;
		Object[] plan = new Object[2];
		Changes.Check check = program -> {
			Address at = Params.address(program, "address", addressText);
			DataType type = TypeResolver.resolve(program, typeText);
			int size = length != null ? length : type.getLength();
			if (size <= 0) {
				throw Changes.invalid(type.getName() + " has no fixed size; give a length.");
			}
			PatchOps.requireWritable(program, at, size);
			AddressRange range = ListingSnapshot.widen(program, at, at.add(size - 1));
			if (!replace && !ListingSnapshot.take(program, range.getMinAddress(),
				range.getMaxAddress()).isEmpty()) {
				throw new RpcException(ErrorCode.CONFLICT, "There is already code or data at " +
					at + ". Pass replace: true to clear it.");
			}
			plan[0] = type;
			plan[1] = range;
		};
		Changes.Forward forward = program -> {
			Address at = Params.address(program, "address", addressText);
			DataType type = (DataType) plan[0];
			AddressRange range = (AddressRange) plan[1];
			JsonArray before =
				ListingSnapshot.take(program, range.getMinAddress(), range.getMaxAddress());
			Listing listing = program.getListing();
			listing.clearCodeUnits(range.getMinAddress(), range.getMaxAddress(), false);
			int size = length != null ? length : type.getLength();
			listing.createData(at, type, size);
			JsonArray after =
				ListingSnapshot.take(program, range.getMinAddress(), range.getMaxAddress());
			return new Changes.Applied(
				ListingSnapshot.target(range.getMinAddress(), range.getMaxAddress()), before,
				after, "define " + type.getDisplayName() + " at " + at, null);
		};
		return Changes.apply(services, ctx, op, "Define data", params, check, forward, null);
	}

	private static JsonObject clear(EngineServices services, CallContext ctx, JsonObject params)
			throws RpcException {
		String startText = Params.requireString(params, "address");
		String endText = Params.string(params, "end");
		AddressRange[] range = new AddressRange[1];
		Changes.Check check = program -> {
			Address start = Params.address(program, "address", startText);
			Address end = endText == null ? start : Params.address(program, "end", endText);
			range[0] = ListingSnapshot.widen(program, start, end);
		};
		Changes.Forward forward = program -> {
			Address start = range[0].getMinAddress();
			Address end = range[0].getMaxAddress();
			JsonArray before = ListingSnapshot.take(program, start, end);
			program.getListing().clearCodeUnits(start, end, false);
			JsonObject extra = new JsonObject();
			extra.addProperty("cleared", before.size());
			return new Changes.Applied(ListingSnapshot.target(start, end), before,
				ListingSnapshot.take(program, start, end),
				"clear " + start + "–" + end + " (" + before.size() + " units)", extra);
		};
		return Changes.apply(services, ctx, CLEAR, "Clear listing", params, check, forward, null);
	}
}
