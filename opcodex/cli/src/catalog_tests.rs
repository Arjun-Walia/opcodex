// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
use super::*;
use serde_json::json;

fn rename_op() -> Value {
    json!({
        "name": "symbol.rename",
        "description": "Renames.",
        "class": "write",
        "params": {
            "type": "object",
            "properties": {
                "programId": {"type": "string"},
                "expectedRevision": {"type": "integer"},
                "dryRun": {"type": "boolean"},
                "newName": {"type": "string"}
            },
            "required": ["programId", "expectedRevision", "newName"]
        }
    })
}

fn args(list: &[&str]) -> Vec<String> {
    list.iter().map(|s| s.to_string()).collect()
}

#[test]
fn params_typed_from_schema() {
    let params = parse_params(
        &rename_op(),
        &args(&["--program-id", "p1", "--expected-revision", "42", "--dry-run", "--new-name", "007"]),
    )
    .unwrap();
    assert_eq!(params["programId"], json!("p1"));
    assert_eq!(params["expectedRevision"], json!(42));
    assert_eq!(params["dryRun"], json!(true));
    assert_eq!(params["newName"], json!("007"));
}

#[test]
fn unknown_param_is_rejected_with_the_valid_names() {
    let err = parse_params(&rename_op(), &args(&["--colour", "red"])).unwrap_err();
    let text = err.to_string();
    assert!(text.contains("--colour"), "{text}");
    assert!(text.contains("--program-id"), "{text}");
}

#[test]
fn integer_param_must_be_a_number() {
    assert!(parse_params(&rename_op(), &args(&["--expected-revision", "ten"])).is_err());
}

#[test]
fn params_json_merges_raw_values() {
    let params = parse_params(
        &rename_op(),
        &args(&["--params-json", "{\"programId\":\"p\",\"newName\":\"x\"}", "--expected-revision", "1"]),
    )
    .unwrap();
    assert_eq!(params["programId"], json!("p"));
    assert_eq!(params["expectedRevision"], json!(1));
}

#[test]
fn kebab_and_camel_convert_both_ways() {
    assert_eq!(camel_from_kebab("expected-revision"), "expectedRevision");
    assert_eq!(kebab_from_camel("bytesBase64"), "bytes-base64");
}

#[test]
fn output_flags_after_the_operation_are_taken_as_global() {
    let (format, rest) = take_output_flags(&rename_op(), &args(&["--program-id", "p", "--format", "text", "--new-name", "x"]));
    assert_eq!(Some("text".to_string()), format);
    assert_eq!(args(&["--program-id", "p", "--new-name", "x"]), rest);
    let (json, rest) = take_output_flags(&rename_op(), &args(&["--json"]));
    assert_eq!(Some("json".to_string()), json);
    assert!(rest.is_empty());
}

#[test]
fn an_operation_with_its_own_format_parameter_keeps_it() {
    let op = serde_json::json!({"name": "report.write", "params": {"type": "object",
        "properties": {"format": {"type": "string"}}}});
    let (format, rest) = take_output_flags(&op, &args(&["--format", "md"]));
    assert_eq!(None, format);
    assert_eq!(args(&["--format", "md"]), rest);
}

#[test]
fn commands_leave_out_terminal_only_and_desktop_only_operations() {
    let catalog = json!([
        {"name": "program.list", "class": "read", "description": "Lists programs."},
        {"name": "policy.get", "class": "read", "description": "Shows the policy."},
        {"name": "policy.requestChange", "class": "read", "description": "Starts a change."},
        {"name": "policy.confirmChange", "class": "read", "description": "Completes a change."},
        {"name": "policy.set", "class": "system", "description": "Desktop only."},
        {"name": "project.close", "class": "write", "description": "Closes the project."}
    ]);
    let listed = commands(&catalog);
    assert!(listed.contains("program.list"), "{listed}");
    assert!(listed.contains("policy.get"), "{listed}");
    assert!(listed.contains("project.close"), "{listed}");
    for hidden in ["policy.requestChange", "policy.confirmChange", "policy.set"] {
        assert!(!listed.contains(hidden), "{hidden} listed:\n{listed}");
    }
    assert_eq!(3, listed.lines().count(), "{listed}");
}

#[test]
fn terminal_only_operations_stay_findable() {
    let catalog = json!([{"name": "policy.requestChange", "class": "read"}]);
    assert!(find(&catalog, "policy.requestChange").is_some());
    assert!(is_terminal_only("policy.confirmChange"));
    assert!(!is_terminal_only("policy.get"));
}

fn debug_start_op() -> Value {
    json!({
        "name": "debug.start",
        "class": "read",
        "params": {
            "type": "object",
            "properties": {
                "programId": {"type": "string"},
                "address": {"type": "string"},
                "registers": {"description": "Starting register values, for example {\"RDI\": \"5\"}."}
            },
            "required": ["programId", "address"]
        }
    })
}

#[test]
fn registers_take_name_equals_value_pairs() {
    let params = parse_params(&debug_start_op(), &args(&["--registers", "RAX=1,rcx=0x10, RDI = -2"])).unwrap();
    assert_eq!(json!({"RAX": "1", "rcx": "0x10", "RDI": "-2"}), params["registers"]);
}

#[test]
fn registers_also_take_a_json_object() {
    let params = parse_params(&debug_start_op(), &args(&["--registers", "{\"RSI\": \"0x10\"}"])).unwrap();
    assert_eq!(json!({"RSI": "0x10"}), params["registers"]);
}

#[test]
fn a_register_without_a_value_is_rejected() {
    let error = parse_params(&debug_start_op(), &args(&["--registers", "RAX"])).unwrap_err().to_string();
    assert!(error.contains("NAME=VALUE"), "{error}");
    let error = parse_params(&debug_start_op(), &args(&["--registers", "RAX=,RBX=1"])).unwrap_err().to_string();
    assert!(error.contains("RAX"), "{error}");
}

#[test]
fn untyped_parameters_still_take_plain_text() {
    let op = json!({"name": "x.y", "params": {"type": "object", "properties": {"note": {"description": "Any."}}}});
    let params = parse_params(&op, &args(&["--note", "hello"])).unwrap();
    assert_eq!(json!("hello"), params["note"]);
}

#[test]
fn help_shows_how_to_give_registers() {
    let text = help(&debug_start_op());
    assert!(text.contains("--registers") && text.contains("NAME=VALUE,..."), "{text}");
}
