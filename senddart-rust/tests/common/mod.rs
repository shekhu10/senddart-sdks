//! Shared one-shot HTTP stub for the 1.1 test files: like the stub in
//! `client_test.rs`, extended to send custom response headers.

#![allow(dead_code)]

use std::io::{Read, Write};
use std::net::TcpListener;
use std::thread::{self, JoinHandle};

use senddart::SendDart;

/// One-shot stub answering `status` + `body` with `extra` response headers
/// (each `"Name: value\r\n"`). Yields the raw request once answered.
pub fn stub(status: u16, body: &'static str, extra: &'static str) -> (String, JoinHandle<String>) {
    let listener = TcpListener::bind("127.0.0.1:0").expect("bind stub listener");
    let addr = listener.local_addr().expect("stub addr");
    let handle = thread::spawn(move || {
        let (mut stream, _) = listener.accept().expect("accept");
        let mut buf: Vec<u8> = Vec::new();
        let mut tmp = [0u8; 4096];
        while let Ok(n) = stream.read(&mut tmp) {
            if n == 0 {
                break;
            }
            buf.extend_from_slice(&tmp[..n]);
            let text = String::from_utf8_lossy(&buf).to_string();
            if let Some((head, rest)) = text.split_once("\r\n\r\n") {
                let length = head
                    .lines()
                    .find_map(|line| {
                        let (name, value) = line.split_once(':')?;
                        name.trim()
                            .eq_ignore_ascii_case("content-length")
                            .then(|| value.trim().parse::<usize>().ok())?
                    })
                    .unwrap_or(0);
                if rest.len() >= length {
                    break;
                }
            }
        }
        let response = format!(
            "HTTP/1.1 {status} Status\r\nContent-Type: application/json\r\n{extra}Content-Length: {}\r\nConnection: close\r\n\r\n{body}",
            body.len(),
        );
        stream
            .write_all(response.as_bytes())
            .expect("write response");
        let _ = stream.flush();
        String::from_utf8_lossy(&buf).to_string()
    });
    (format!("http://{addr}"), handle)
}

pub fn client(base_url: String) -> SendDart {
    SendDart::with_base_url("mb_test_key", base_url)
}

pub fn body_of(request: &str) -> serde_json::Value {
    let (_, body) = request.split_once("\r\n\r\n").expect("header/body split");
    serde_json::from_str(body).expect("JSON request body")
}

pub fn assert_line(request: &str, line: &str) {
    assert!(
        request.starts_with(&format!("{line} HTTP/1.1")),
        "got: {request}"
    );
}
