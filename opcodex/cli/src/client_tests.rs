// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
use super::*;
use std::fs;
use std::path::Path;

fn touch(path: &Path) {
    fs::create_dir_all(path.parent().unwrap()).unwrap();
    fs::write(path, b"").unwrap();
}

fn temp_tree(name: &str) -> PathBuf {
    let mut bytes = [0u8; 6];
    getrandom::fill(&mut bytes).unwrap();
    let suffix: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    let dir = std::env::temp_dir().join(format!("opcodex-resolve-{name}-{suffix}"));
    fs::create_dir_all(&dir).unwrap();
    dir
}

fn java_name() -> &'static str {
    if cfg!(windows) { "java.exe" } else { "java" }
}

fn exe_name() -> &'static str {
    if cfg!(windows) { "opcodex.exe" } else { "opcodex" }
}

#[test]
fn installed_layout_resolves_bundled_runtime() {
    let root = temp_tree("installed");
    touch(&root.join("runtime").join("bin").join(java_name()));
    touch(&root.join("app/Ghidra/Framework/Utility/lib/Utility.jar"));
    let exe = root.join(exe_name());
    touch(&exe);

    let command = resolve_engine_from(&exe, None, None, None).unwrap();
    assert_eq!(root.join("runtime").join("bin").join(java_name()).to_string_lossy(), command[0]);
    assert!(command.contains(&"-Djava.system.class.loader=ghidra.GhidraClassLoader".to_string()));
    assert!(command.contains(&"-Djava.awt.headless=true".to_string()));
    let cp = command.iter().position(|a| a == "-cp").unwrap();
    assert!(command[cp + 1].ends_with("Utility.jar"));
    assert_eq!(["ghidra.Ghidra", "io.opcodex.engine.EngineMain"], command[command.len() - 2..]);
}

#[test]
fn installed_layout_also_works_from_app_support() {
    let root = temp_tree("installed-support");
    touch(&root.join("runtime").join("bin").join(java_name()));
    touch(&root.join("app/Ghidra/Framework/Utility/lib/Utility.jar"));
    let exe = root.join("app").join("support").join(exe_name());
    touch(&exe);
    let command = resolve_engine_from(&exe, None, None, None).unwrap();
    assert_eq!(root.join("runtime").join("bin").join(java_name()).to_string_lossy(), command[0]);
}

#[test]
fn portable_layout_uses_java_home() {
    let dist = temp_tree("portable");
    touch(&dist.join("Ghidra/Framework/Utility/lib/Utility.jar"));
    let exe = dist.join("support").join(exe_name());
    touch(&exe);
    let java_home = temp_tree("jdk");
    touch(&java_home.join("bin").join(java_name()));

    let command = resolve_engine_from(&exe, None, Some(java_home.clone()), None).unwrap();
    assert_eq!(java_home.join("bin").join(java_name()).to_string_lossy(), command[0]);
    let cp = command.iter().position(|a| a == "-cp").unwrap();
    assert_eq!(dist.join("Ghidra/Framework/Utility/lib/Utility.jar").to_string_lossy(), command[cp + 1]);
}

#[test]
fn portable_layout_falls_back_to_java_on_path() {
    let dist = temp_tree("portable-path");
    touch(&dist.join("Ghidra/Framework/Utility/lib/Utility.jar"));
    let exe = dist.join("support").join(exe_name());
    touch(&exe);
    let path_dir = temp_tree("pathdir");
    touch(&path_dir.join(java_name()));
    let command = resolve_engine_from(&exe, None, None, Some(path_dir.clone().into_os_string())).unwrap();
    assert_eq!(path_dir.join(java_name()).to_string_lossy(), command[0]);
}

#[test]
fn env_command_wins() {
    let root = temp_tree("env");
    let exe = root.join(exe_name());
    let command =
        resolve_engine_from(&exe, Some("\"C:/My Java/java\" @args Main".to_string()), None, None).unwrap();
    assert_eq!(vec!["C:/My Java/java", "@args", "Main"], command);
}

#[test]
fn nothing_found_explains() {
    let root = temp_tree("empty");
    let exe = root.join(exe_name());
    let error = resolve_engine_from(&exe, None, None, None).unwrap_err().to_string();
    assert!(error.contains("OPCODEX_ENGINE_CMD"), "{error}");
    assert!(error.contains("reinstall"), "{error}");
}

fn session_with_port(name: &str, port: u16) -> PathBuf {
    let dir = temp_tree(name);
    fs::write(dir.join("engine.json"), format!("{{\"port\": {port}}}")).unwrap();
    fs::write(dir.join("client.token"), "test-token\n").unwrap();
    dir
}

#[test]
fn an_engine_that_accepts_but_never_answers_fails_within_the_timeout() {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        let (stream, _) = listener.accept().unwrap();
        std::thread::sleep(Duration::from_secs(10));
        drop(stream);
    });
    let dir = session_with_port("silent", port);

    let started = std::time::Instant::now();
    let outcome = Client::connect_running_in(&dir, "cli", Duration::from_millis(300));
    let elapsed = started.elapsed();

    let error = outcome.err().expect("a silent engine is an error").to_string();
    assert!(elapsed < Duration::from_secs(3), "took {elapsed:?}");
    assert!(error.contains("didn't answer"), "{error}");
    assert!(error.contains(&port.to_string()), "{error}");
}

#[test]
fn an_engine_that_answers_is_used() {
    let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        let (stream, _) = listener.accept().unwrap();
        let mut writer = stream.try_clone().unwrap();
        let mut reader = BufReader::new(stream);
        let mut line = String::new();
        while reader.read_line(&mut line).unwrap_or(0) > 0 {
            let request: Value = serde_json::from_str(&line).unwrap();
            let reply = json!({"jsonrpc": "2.0", "id": request["id"], "result": {"engineVersion": "t"}});
            writer.write_all((reply.to_string() + "\n").as_bytes()).unwrap();
            line.clear();
        }
    });
    let dir = session_with_port("answers", port);

    let mut client = Client::connect_running_in(&dir, "cli", Duration::from_secs(5))
        .unwrap()
        .expect("a running engine");
    assert!(client.is_shared());
    assert_eq!(json!("t"), client.call("engine.info", json!({})).unwrap()["engineVersion"]);
}

#[test]
fn no_session_file_or_a_closed_port_means_no_running_engine() {
    let empty = temp_tree("no-session");
    assert!(Client::connect_running_in(&empty, "cli", Duration::from_secs(1)).unwrap().is_none());
    let port = {
        let listener = std::net::TcpListener::bind("127.0.0.1:0").unwrap();
        listener.local_addr().unwrap().port()
    };
    let stale = session_with_port("stale", port);
    assert!(Client::connect_running_in(&stale, "cli", Duration::from_secs(1)).unwrap().is_none());
}
