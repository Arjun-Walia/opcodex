/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.ops;

import java.util.List;

import com.google.gson.*;

import ghidra.app.cmd.function.ApplyFunctionSignatureCmd;
import ghidra.app.cmd.function.FunctionRenameOption;
import ghidra.app.util.cparser.C.ParseException;
import ghidra.app.util.parser.FunctionSignatureParser;
import ghidra.program.model.address.Address;
import ghidra.program.model.data.DataType;
import ghidra.program.model.data.FunctionDefinitionDataType;
import ghidra.program.model.listing.*;
import ghidra.program.model.symbol.*;
import ghidra.util.exception.CancelledException;
import ghidra.util.exception.InvalidInputException;
import io.opcodex.engine.catalog.*;
import io.opcodex.engine.rpc.ErrorCode;
import io.opcodex.engine.rpc.RpcException;
import io.opcodex.engine.session.CallContext;
import io.opcodex.engine.spi.EngineServices;

/** Retyping variables and globals, and editing function signatures. Journaled, revertible. */
final class VariableOps {

	static final String RETYPE = "variable.retype";
	static final String SIGNATURE = "function.setSignature";

	/** Target {function, variable}, or a listing range for globals; value: the type path. */
	static final Changes.Kind VARIABLE = new Changes.Kind() {
		@Override
		public JsonElement snapshot(Program program, JsonObject target) throws RpcException {
			if (target.has("start")) {
				return ListingSnapshot.KIND.snapshot(program, target);
			}
			return new JsonPrimitive(variable(program, target).getDataType().getPathName());
		}

		@Override
		public void restore(Program program, JsonObject target, JsonElement value)
				throws Exception {
			if (target.has("start")) {
				ListingSnapshot.KIND.restore(program, target, value);
				return;
			}
			setType(variable(program, target), TypeResolver.resolve(program, value.getAsString()));
		}
	};

	/** Target {function}; value: {prototype, callingConvention}. */
	static final Changes.Kind SIGNATURE_KIND = new Changes.Kind() {
		@Override
		public JsonElement snapshot(Program program, JsonObject target) throws RpcException {
			Function function = function(program, target.get("function").getAsString());
			JsonObject out = new JsonObject();
			out.addProperty("prototype", function.getPrototypeString(false, false));
			out.addProperty("callingConvention", function.getCallingConventionName());
			return out;
		}

		@Override
		public void restore(Program program, JsonObject target, JsonElement value)
				throws Exception {
			JsonObject sig = value.getAsJsonObject();
			Function function = function(program, target.get("function").getAsString());
			applySignature(program, function, parse(program, function,
				sig.get("prototype").getAsString()), sig.get("callingConvention").getAsString());
		}
	};

	private VariableOps() {
	}

	static List<Operation> operations(EngineServices services) {
		JsonObject retype = FunctionOps.programParam();
		Schemas.property(retype, "type",
			Schemas.string("New type, e.g. uint, char *, /net/Header."), true);
		Schemas.property(retype, "function",
			Schemas.string("Address in the function, for a parameter or local variable."), false);
		Schemas.property(retype, "variable",
			Schemas.string("Parameter or local variable name, with function."), false);
		Schemas.property(retype, "address",
			Schemas.string("Address of a global, instead of function and variable."), false);
		EditOps.revisionParam(retype);

		JsonObject signature = FunctionOps.programParam();
		Schemas.property(signature, "function", Schemas.string("Address in the function."), true);
		Schemas.property(signature, "prototype",
			Schemas.string("C prototype, e.g. int parse(char * buf, size_t len)."), true);
		Schemas.property(signature, "callingConvention",
			Schemas.string("Calling convention name, e.g. __stdcall (default: keep)."), false);
		EditOps.revisionParam(signature);

		return List.of(
			new Operation(RETYPE,
				"Changes the type of a function's parameter or local variable, or of a global at " +
					"an address. Recorded in history and revertible.",
				OperationClass.WRITE, retype, Schemas.any("New revision and history entry."),
				(ctx, params) -> retype(services, ctx, params)),
			new Operation(SIGNATURE,
				"Sets a function's signature from a C prototype: name, return type and " +
					"parameters. Recorded in history and revertible.",
				OperationClass.WRITE, signature, Schemas.any("New revision and history entry."),
				(ctx, params) -> setSignature(services, ctx, params)));
	}

	private static JsonObject retype(EngineServices services, CallContext ctx, JsonObject params)
			throws RpcException {
		String functionText = Params.string(params, "function");
		String name = Params.string(params, "variable");
		if (functionText == null || name == null) {
			if (Params.string(params, "address") == null) {
				throw Changes.invalid("Give function and variable, or the address of a global.");
			}
			return ListingOps.defineData(services, ctx, RETYPE, params);
		}
		String typeText = Params.requireString(params, "type");
		JsonObject target = new JsonObject();
		DataType[] type = new DataType[1];
		Changes.Check check = program -> {
			target.addProperty("function", function(program, functionText).getEntryPoint()
					.toString());
			target.addProperty("variable", name);
			variable(program, target);
			type[0] = TypeResolver.resolve(program, typeText);
			if (type[0].getLength() <= 0) {
				throw Changes.invalid(type[0].getName() + " has no fixed size.");
			}
		};
		Changes.Forward forward = program -> {
			JsonElement before = VARIABLE.snapshot(program, target);
			setType(variable(program, target), type[0]);
			JsonElement after = VARIABLE.snapshot(program, target);
			return new Changes.Applied(target, before, after, "retype " + name + ": " +
				before.getAsString() + " → " + after.getAsString(), null);
		};
		return Changes.apply(services, ctx, RETYPE, "Retype variable", params, check, forward,
			null);
	}

	private static JsonObject setSignature(EngineServices services, CallContext ctx,
			JsonObject params) throws RpcException {
		String functionText = Params.requireString(params, "function");
		String prototype = Params.requireString(params, "prototype");
		String convention = Params.string(params, "callingConvention");
		JsonObject target = new JsonObject();
		FunctionDefinitionDataType[] parsed = new FunctionDefinitionDataType[1];
		Changes.Check check = program -> {
			Function function = function(program, functionText);
			target.addProperty("function", function.getEntryPoint().toString());
			parsed[0] = parse(program, function, prototype);
			if (convention != null && !knownConvention(program, convention)) {
				throw Changes.invalid("Unknown calling convention " + convention + ".");
			}
		};
		Changes.Forward forward = program -> {
			Function function = function(program, functionText);
			JsonElement before = SIGNATURE_KIND.snapshot(program, target);
			applySignature(program, function, parsed[0],
				convention != null ? convention : function.getCallingConventionName());
			JsonElement after = SIGNATURE_KIND.snapshot(program, target);
			return new Changes.Applied(target, before, after, "signature " +
				prototypeOf(before) + " → " + prototypeOf(after), null);
		};
		return Changes.apply(services, ctx, SIGNATURE, "Set signature", params, check, forward,
			null);
	}

	private static String prototypeOf(JsonElement snapshot) {
		return snapshot.getAsJsonObject().get("prototype").getAsString();
	}

	private static boolean knownConvention(Program program, String name) {
		return program.getFunctionManager().getCallingConventionNames().contains(name) ||
			Function.UNKNOWN_CALLING_CONVENTION_STRING.equals(name) ||
			Function.DEFAULT_CALLING_CONVENTION_STRING.equals(name);
	}

	static Function function(Program program, String addressText) throws RpcException {
		Address address = Params.address(program, "function", addressText);
		Function function = program.getFunctionManager().getFunctionContaining(address);
		if (function == null) {
			throw new RpcException(ErrorCode.NOT_FOUND, "No function contains " + address);
		}
		return function;
	}

	static Variable variable(Program program, JsonObject target) throws RpcException {
		Function function = function(program, target.get("function").getAsString());
		String name = target.get("variable").getAsString();
		for (Variable variable : function.getAllVariables()) {
			if (variable.getName().equals(name)) {
				return variable;
			}
		}
		throw new RpcException(ErrorCode.NOT_FOUND,
			function.getName() + " has no parameter or local named " + name);
	}

	private static void setType(Variable variable, DataType type) throws RpcException {
		try {
			if (variable instanceof Parameter) {
				variable.setDataType(type, SourceType.USER_DEFINED);
			}
			else {
				variable.setDataType(type, true, true, SourceType.USER_DEFINED);
			}
		}
		catch (InvalidInputException e) {
			throw Changes.invalid("Can't give " + variable.getName() + " that type: " +
				e.getMessage());
		}
	}

	private static FunctionDefinitionDataType parse(Program program, Function function,
			String prototype) throws RpcException {
		try {
			return new FunctionSignatureParser(program.getDataTypeManager(), null)
					.parse(function.getSignature(), prototype);
		}
		catch (ParseException | CancelledException | RuntimeException e) {
			throw Changes.invalid("Couldn't read the prototype: " + e.getMessage());
		}
	}

	private static void applySignature(Program program, Function function,
			FunctionDefinitionDataType signature, String convention) throws Exception {
		ApplyFunctionSignatureCmd cmd = new ApplyFunctionSignatureCmd(function.getEntryPoint(),
			signature, SourceType.USER_DEFINED, true, FunctionRenameOption.RENAME);
		if (!cmd.applyTo(program)) {
			throw Changes.invalid("Couldn't apply the signature: " + cmd.getStatusMsg());
		}
		if (!convention.equals(function.getCallingConventionName())) {
			function.setCallingConvention(convention);
		}
	}
}
