//! Fast, constant-RAM SQLite pre-import validator & header inspector in Rust.
//!
//! Validates the 16-byte SQLite magic header, reads page size, page count, and
//! `user_version` (bytes 60..64 BE), enforces size limits, and streams SHA-256
//! without loading large (30-200 MB+) AyuGram backups into the JVM heap.

use serde::Serialize;
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::Read;

const SQLITE_MAGIC: &[u8; 16] = b"SQLite format 3\0";
const CHUNK_SIZE: usize = 64 * 1024;

#[derive(Serialize)]
struct SqliteInspectResult {
    ok: bool,
    file_size: u64,
    page_size: u32,
    page_count: u32,
    user_version: i32,
    sha256: String,
    error: Option<String>,
}

/// Inspects a SQLite database file and streams its SHA-256 digest.
/// Accepts any valid SQLite `user_version` (including v21..v27 and newer v28..v39+).
pub fn inspect_sqlite_file(path: &str, max_bytes: u64) -> String {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return serde_json::to_string(&SqliteInspectResult {
                ok: false,
                file_size: 0,
                page_size: 0,
                page_count: 0,
                user_version: 0,
                sha256: String::new(),
                error: Some(format!("open failed: {e}")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let mut header = [0u8; 100];
    let mut hdr_read = 0usize;
    while hdr_read < header.len() {
        match file.read(&mut header[hdr_read..]) {
            Ok(0) => break,
            Ok(n) => hdr_read += n,
            Err(e) => {
                return serde_json::to_string(&SqliteInspectResult {
                    ok: false,
                    file_size: hdr_read as u64,
                    page_size: 0,
                    page_count: 0,
                    user_version: 0,
                    sha256: String::new(),
                    error: Some(format!("header read failed: {e}")),
                })
                .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
            }
        }
    }

    if hdr_read < 100 || &header[0..16] != SQLITE_MAGIC {
        return serde_json::to_string(&SqliteInspectResult {
            ok: false,
            file_size: hdr_read as u64,
            page_size: 0,
            page_count: 0,
            user_version: 0,
            sha256: String::new(),
            error: Some("Invalid SQLite header".to_string()),
        })
        .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
    }

    let raw_page_size = u16::from_be_bytes([header[16], header[17]]) as u32;
    let page_size = if raw_page_size == 1 { 65536 } else { raw_page_size };
    let page_count = u32::from_be_bytes([header[28], header[29], header[30], header[31]]);
    let user_version = i32::from_be_bytes([header[60], header[61], header[62], header[63]]);

    let mut hasher = Sha256::new();
    hasher.update(&header[..hdr_read]);
    let mut total = hdr_read as u64;
    let mut buf = [0u8; CHUNK_SIZE];

    loop {
        let n = match file.read(&mut buf) {
            Ok(0) => break,
            Ok(n) => n,
            Err(e) => {
                return serde_json::to_string(&SqliteInspectResult {
                    ok: false,
                    file_size: total,
                    page_size,
                    page_count,
                    user_version,
                    sha256: String::new(),
                    error: Some(format!("read failed: {e}")),
                })
                .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
            }
        };
        total = total.saturating_add(n as u64);
        if max_bytes > 0 && total > max_bytes {
            return serde_json::to_string(&SqliteInspectResult {
                ok: false,
                file_size: total,
                page_size,
                page_count,
                user_version,
                sha256: String::new(),
                error: Some(format!("database exceeds size limit ({total} > {max_bytes})")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
        hasher.update(&buf[..n]);
    }

    serde_json::to_string(&SqliteInspectResult {
        ok: true,
        file_size: total,
        page_size,
        page_count,
        user_version,
        sha256: hex::encode(hasher.finalize()),
        error: None,
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_sqlite_header_and_user_version() {
        let mut p = std::env::temp_dir();
        p.push("tg_ayu_hdr_test.sqlite");
        let mut buf = vec![0u8; 4096];
        buf[0..16].copy_from_slice(SQLITE_MAGIC);
        buf[16..18].copy_from_slice(&4096u16.to_be_bytes());
        buf[28..32].copy_from_slice(&1u32.to_be_bytes());
        buf[60..64].copy_from_slice(&39i32.to_be_bytes());
        std::fs::write(&p, &buf).unwrap();

        let res = inspect_sqlite_file(p.to_str().unwrap(), 1024 * 1024);
        assert!(res.contains(r#""ok":true"#), "{res}");
        assert!(res.contains(r#""user_version":39"#), "{res}");
        assert!(res.contains(r#""page_size":4096"#), "{res}");
        let _ = std::fs::remove_file(&p);
    }

    #[test]
    fn rejects_invalid_header() {
        let mut p = std::env::temp_dir();
        p.push("tg_ayu_bad_hdr.sqlite");
        std::fs::write(&p, b"not a sqlite database file at all").unwrap();
        let res = inspect_sqlite_file(p.to_str().unwrap(), 1024 * 1024);
        assert!(res.contains("Invalid SQLite header"), "{res}");
        let _ = std::fs::remove_file(&p);
    }
}
