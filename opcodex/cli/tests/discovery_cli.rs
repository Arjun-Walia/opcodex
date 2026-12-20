// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
use std::net::TcpListener;
use std::process::Command;
use std::time::{Duration, Instant};

#[test]
fn a_silent_engine_fails_the_command_quickly_with_a_clear_message() {
    let listener = TcpListener::bind("127.0.0.1:0").unwrap();
    let port = listener.local_addr().unwrap().port();
    std::thread::spawn(move || {
        // Accept every connection and keep it open without ever answering.
        let mut held = Vec::new();
        for stream in listener.incoming() {
            held.push(stream);
        }
    });
    let mut bytes = [0u8; 6];
    getrandom::fill(&mut bytes).unwrap();
    let suffix: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    let dir = std::env::temp_dir().join(format!("opcodex-discovery-{suffix}"));
    std::fs::create_dir_all(&dir).unwrap();
    std::fs::write(dir.join("engine.json"), format!("{{\"port\": {port}}}")).unwrap();
    std::fs::write(dir.join("client.token"), "token").unwrap();

    let started = Instant::now();
    let out = Command::new(env!("CARGO_BIN_EXE_opcodex"))
        .arg("commands")
        .env("OPCODEX_SESSION_DIR", &dir)
        .env_remove("OPCODEX_ENGINE_CMD")
        .output()
        .unwrap();

    assert!(started.elapsed() < Duration::from_secs(20), "took {:?}", started.elapsed());
    assert_eq!(Some(1), out.status.code());
    let stderr = String::from_utf8_lossy(&out.stderr);
    assert!(stderr.contains("didn't answer"), "{stderr}");
    assert!(stderr.contains(&port.to_string()), "{stderr}");
}
