//! Memory-safe plugin file & archive verification in Rust.
//!
//! Exposes pure data-in / JSON-out functions for verifying `.plugin`, `.elyx`,
//! and `.eaf` artifacts with constant-RAM streaming SHA-256 hashing, constant-time
//! digest comparison, zip-bomb limits, and path-traversal protection.

use serde::Serialize;
use sha2::{Digest, Sha256};
use std::fs::File;
use std::io::Read;
use std::path::Path;
use zip::ZipArchive;

const CHUNK_SIZE: usize = 64 * 1024;

#[derive(Serialize)]
struct VerifyResult {
    ok: bool,
    size: u64,
    sha256: String,
    error: Option<String>,
}

#[derive(Serialize)]
struct ArchiveResult {
    ok: bool,
    entry_count: usize,
    total_uncompressed_bytes: u64,
    sha256: String,
    has_python_entry: bool,
    has_manifest: bool,
    error: Option<String>,
}

fn ct_eq_ascii_lower(a: &str, b: &str) -> bool {
    let ab = a.as_bytes();
    let bb = b.as_bytes();
    if ab.len() != bb.len() {
        return false;
    }
    let mut diff: u8 = 0;
    for (&x, &y) in ab.iter().zip(bb.iter()) {
        diff |= x.to_ascii_lowercase() ^ y.to_ascii_lowercase();
    }
    diff == 0
}

fn is_safe_entry_name(name: &str) -> bool {
    if name.is_empty() || name.contains('\0') {
        return false;
    }
    if name.starts_with('/') || name.starts_with('\\') {
        return false;
    }
    // Reject Windows drive prefixes (e.g. C:\)
    let bytes = name.as_bytes();
    if bytes.len() >= 2 && bytes[1] == b':' && bytes[0].is_ascii_alphabetic() {
        return false;
    }
    for segment in name.split(|c| c == '/' || c == '\\') {
        if segment == ".." {
            return false;
        }
    }
    true
}

fn stream_sha256(path: &Path, max_bytes: u64) -> Result<(String, u64), String> {
    let mut file = File::open(path).map_err(|e| format!("open failed: {e}"))?;
    let mut hasher = Sha256::new();
    let mut buf = [0u8; CHUNK_SIZE];
    let mut total: u64 = 0;

    loop {
        let n = file.read(&mut buf).map_err(|e| format!("read failed: {e}"))?;
        if n == 0 {
            break;
        }
        total = total.saturating_add(n as u64);
        if max_bytes > 0 && total > max_bytes {
            return Err(format!("file exceeds limit ({total} > {max_bytes} bytes)"));
        }
        hasher.update(&buf[..n]);
    }
    Ok((hex::encode(hasher.finalize()), total))
}

/// Streams `path`, checks size <= `max_bytes`, and verifies SHA-256 matches
/// `expected_hex` (case-insensitive, constant-time). If `expected_hex` is empty,
/// only size and digest computation are performed.
pub fn verify_file_sha256(path: &str, expected_hex: &str, max_bytes: u64) -> String {
    let result = match stream_sha256(Path::new(path), max_bytes) {
        Ok((digest, size)) => {
            let expected = expected_hex.trim();
            if !expected.is_empty() && !ct_eq_ascii_lower(&digest, expected) {
                VerifyResult {
                    ok: false,
                    size,
                    sha256: digest,
                    error: Some("SHA-256 mismatch".to_string()),
                }
            } else {
                VerifyResult {
                    ok: true,
                    size,
                    sha256: digest,
                    error: None,
                }
            }
        }
        Err(err) => VerifyResult {
            ok: false,
            size: 0,
            sha256: String::new(),
            error: Some(err),
        },
    };
    serde_json::to_string(&result).unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string())
}

/// Inspects a `.elyx` / `.eaf` / `.zip` plugin archive without extracting it.
/// Enforces entry-count and total uncompressed byte limits and rejects path traversal.
pub fn inspect_archive(path: &str, max_entries: usize, max_total_bytes: u64) -> String {
    let p = Path::new(path);
    let sha = match stream_sha256(p, max_total_bytes) {
        Ok((d, _)) => d,
        Err(err) => {
            return serde_json::to_string(&ArchiveResult {
                ok: false,
                entry_count: 0,
                total_uncompressed_bytes: 0,
                sha256: String::new(),
                has_python_entry: false,
                has_manifest: false,
                error: Some(err),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let file = match File::open(p) {
        Ok(f) => f,
        Err(e) => {
            return serde_json::to_string(&ArchiveResult {
                ok: false,
                entry_count: 0,
                total_uncompressed_bytes: 0,
                sha256: sha,
                has_python_entry: false,
                has_manifest: false,
                error: Some(format!("open failed: {e}")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let mut archive = match ZipArchive::new(file) {
        Ok(a) => a,
        Err(e) => {
            return serde_json::to_string(&ArchiveResult {
                ok: false,
                entry_count: 0,
                total_uncompressed_bytes: 0,
                sha256: sha,
                has_python_entry: false,
                has_manifest: false,
                error: Some(format!("invalid archive: {e}")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let count = archive.len();
    if max_entries > 0 && count > max_entries {
        return serde_json::to_string(&ArchiveResult {
            ok: false,
            entry_count: count,
            total_uncompressed_bytes: 0,
            sha256: sha,
            has_python_entry: false,
            has_manifest: false,
            error: Some(format!("too many archive entries ({count} > {max_entries})")),
        })
        .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
    }

    let mut total_uncompressed: u64 = 0;
    let mut has_py = false;
    let mut has_manifest = false;

    for i in 0..count {
        let entry = match archive.by_index_raw(i) {
            Ok(e) => e,
            Err(e) => {
                return serde_json::to_string(&ArchiveResult {
                    ok: false,
                    entry_count: count,
                    total_uncompressed_bytes: total_uncompressed,
                    sha256: sha,
                    has_python_entry: has_py,
                    has_manifest,
                    error: Some(format!("corrupt entry #{i}: {e}")),
                })
                .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
            }
        };

        let name = entry.name();
        if !is_safe_entry_name(name) {
            return serde_json::to_string(&ArchiveResult {
                ok: false,
                entry_count: count,
                total_uncompressed_bytes: total_uncompressed,
                sha256: sha,
                has_python_entry: has_py,
                has_manifest,
                error: Some(format!("unsafe archive path: {name}")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }

        total_uncompressed = total_uncompressed.saturating_add(entry.size());
        if max_total_bytes > 0 && total_uncompressed > max_total_bytes {
            return serde_json::to_string(&ArchiveResult {
                ok: false,
                entry_count: count,
                total_uncompressed_bytes: total_uncompressed,
                sha256: sha,
                has_python_entry: has_py,
                has_manifest,
                error: Some(format!(
                    "archive exceeds uncompressed limit ({total_uncompressed} > {max_total_bytes})"
                )),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }

        let lower = name.to_ascii_lowercase();
        if lower.ends_with(".py") {
            has_py = true;
        }
        if lower.ends_with("manifest.json") || lower.ends_with("extera-plugins.json") {
            has_manifest = true;
        }
    }

    serde_json::to_string(&ArchiveResult {
        ok: true,
        entry_count: count,
        total_uncompressed_bytes: total_uncompressed,
        sha256: sha,
        has_python_entry: has_py,
        has_manifest,
        error: None,
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;

    #[test]
    fn rejects_traversal_paths() {
        assert!(!is_safe_entry_name("../evil.py"));
        assert!(!is_safe_entry_name("a/../../evil.py"));
        assert!(!is_safe_entry_name("/etc/passwd"));
        assert!(!is_safe_entry_name("C:\\Windows\\System32\\x"));
        assert!(is_safe_entry_name("quanta/main.py"));
        assert!(is_safe_entry_name("manifest.json"));
    }

    #[test]
    fn verifies_sha256_and_size() {
        let mut p = std::env::temp_dir();
        p.push("tg_verify_test.bin");
        let data = b"telegator-rust-verify";
        std::fs::write(&p, data).unwrap();
        let expected = hex::encode(Sha256::digest(data));

        let ok_json = verify_file_sha256(p.to_str().unwrap(), &expected.to_uppercase(), 1024);
        assert!(ok_json.contains(r#""ok":true"#), "{ok_json}");

        let bad_json = verify_file_sha256(p.to_str().unwrap(), &"0".repeat(64), 1024);
        assert!(bad_json.contains(r#""ok":false"#), "{bad_json}");

        let big_json = verify_file_sha256(p.to_str().unwrap(), &expected, 4);
        assert!(big_json.contains("exceeds limit"), "{big_json}");

        let _ = std::fs::remove_file(&p);
    }

    #[test]
    fn inspects_valid_and_malicious_archives() {
        let mut p = std::env::temp_dir();
        p.push("tg_archive_ok.zip");
        {
            let f = File::create(&p).unwrap();
            let mut zw = zip::ZipWriter::new(f);
            zw.start_file("plugin/main.py", SimpleFileOptions::default()).unwrap();
            zw.write_all(b"__id__ = 'demo'").unwrap();
            zw.start_file("manifest.json", SimpleFileOptions::default()).unwrap();
            zw.write_all(b"{}").unwrap();
            zw.finish().unwrap();
        }
        let ok = inspect_archive(p.to_str().unwrap(), 100, 1024 * 1024);
        assert!(ok.contains(r#""ok":true"#), "{ok}");
        assert!(ok.contains(r#""has_python_entry":true"#), "{ok}");
        assert!(ok.contains(r#""has_manifest":true"#), "{ok}");
        let _ = std::fs::remove_file(&p);

        let mut bad = std::env::temp_dir();
        bad.push("tg_archive_bad.zip");
        {
            let f = File::create(&bad).unwrap();
            let mut zw = zip::ZipWriter::new(f);
            zw.start_file("../escape.py", SimpleFileOptions::default()).unwrap();
            zw.write_all(b"x = 1").unwrap();
            zw.finish().unwrap();
        }
        let res = inspect_archive(bad.to_str().unwrap(), 100, 1024 * 1024);
        assert!(res.contains("unsafe archive path"), "{res}");
        let _ = std::fs::remove_file(&bad);
    }
}
