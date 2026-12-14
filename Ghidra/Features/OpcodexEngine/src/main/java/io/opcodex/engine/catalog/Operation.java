/* Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0 */
package io.opcodex.engine.catalog;

import java.util.Objects;

import com.google.gson.JsonObject;

/**
 * One operation in the catalog: the single declaration shared by the UI, CLI and MCP.
 * An unlisted operation can be called but is left out of {@code catalog.list}, for operations
 * that only a dedicated client command uses (such as the terminal policy confirmation).
 */
public record Operation(String name, String description, OperationClass cls,
		JsonObject paramsSchema, JsonObject resultSchema, OperationHandler handler,
		boolean listed) {

	public Operation {
		Objects.requireNonNull(name, "name");
		Objects.requireNonNull(description, "description");
		Objects.requireNonNull(cls, "cls");
		Objects.requireNonNull(paramsSchema, "paramsSchema");
		Objects.requireNonNull(resultSchema, "resultSchema");
		Objects.requireNonNull(handler, "handler");
	}

	/** A listed operation. */
	public Operation(String name, String description, OperationClass cls,
			JsonObject paramsSchema, JsonObject resultSchema, OperationHandler handler) {
		this(name, description, cls, paramsSchema, resultSchema, handler, true);
	}

	/** The same operation, left out of {@code catalog.list}. */
	public Operation unlisted() {
		return new Operation(name, description, cls, paramsSchema, resultSchema, handler, false);
	}
}
