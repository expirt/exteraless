//! High-speed, memory-safe Rust utilities for the Telegator Plugin Catalog:
//! - Strict `extera-plugins.json` (schema v1) validation
//! - Universal multi-repo search & relevance ranking
//! - Python plugin metadata extraction without starting Chaquopy

use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::collections::HashSet;

#[derive(Serialize)]
struct ValidateRepoResult {
    ok: bool,
    plugin_count: usize,
    skipped_count: usize,
    error: Option<String>,
}

fn is_valid_sha256_hex(s: &str) -> bool {
    s.len() == 64 && s.bytes().all(|b| b.is_ascii_hexdigit())
}

fn is_safe_plugin_file_ref(s: &str) -> bool {
    if s.is_empty() || s.contains('\0') {
        return false;
    }
    if s.starts_with("https://") {
        return true;
    }
    if s.starts_with("http://") || s.starts_with('/') || s.starts_with('\\') {
        return false;
    }
    !s.split(|c| c == '/' || c == '\\').any(|seg| seg == "..")
}

/// Strictly validates an `extera-plugins.json` schema v1 payload.
pub fn validate_repo_json(json_str: &str) -> String {
    let root: Value = match serde_json::from_str(json_str) {
        Ok(v) => v,
        Err(e) => {
            return serde_json::to_string(&ValidateRepoResult {
                ok: false,
                plugin_count: 0,
                skipped_count: 0,
                error: Some(format!("invalid JSON: {e}")),
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let schema = root.get("schema").and_then(Value::as_i64).unwrap_or(0);
    if schema != 1 {
        return serde_json::to_string(&ValidateRepoResult {
            ok: false,
            plugin_count: 0,
            skipped_count: 0,
            error: Some(format!("unsupported repository schema: {schema} (expected 1)")),
        })
        .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
    }

    let plugins = match root.get("plugins").and_then(Value::as_array) {
        Some(arr) => arr,
        None => {
            return serde_json::to_string(&ValidateRepoResult {
                ok: true,
                plugin_count: 0,
                skipped_count: 0,
                error: None,
            })
            .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string());
        }
    };

    let mut seen_ids = HashSet::new();
    let mut valid_count = 0usize;
    let mut skipped_count = 0usize;

    for p in plugins {
        let obj = match p.as_object() {
            Some(o) => o,
            None => {
                skipped_count += 1;
                continue;
            }
        };
        let id = obj.get("id").and_then(Value::as_str).unwrap_or("").trim();
        let name = obj.get("name").and_then(Value::as_str).unwrap_or("").trim();
        let version = obj.get("version").and_then(Value::as_str).unwrap_or("").trim();
        let file = obj.get("file").and_then(Value::as_str).unwrap_or("").trim();
        let sha = obj.get("sha256").and_then(Value::as_str).unwrap_or("").trim();
        let size = obj.get("size").and_then(Value::as_i64).unwrap_or(-1);

        if id.is_empty()
            || name.is_empty()
            || version.is_empty()
            || size <= 0
            || !is_safe_plugin_file_ref(file)
            || !is_valid_sha256_hex(sha)
            || !seen_ids.insert(id.to_ascii_lowercase())
        {
            skipped_count += 1;
            continue;
        }
        valid_count += 1;
    }

    serde_json::to_string(&ValidateRepoResult {
        ok: true,
        plugin_count: valid_count,
        skipped_count,
        error: None,
    })
    .unwrap_or_else(|_| r#"{"ok":false,"error":"serialize"}"#.to_string())
}

#[derive(Deserialize)]
struct SearchItem {
    #[serde(default)]
    name: String,
    #[serde(default)]
    id: String,
    #[serde(default)]
    description: String,
    #[serde(default)]
    author: String,
    #[serde(default)]
    category: String,
    #[serde(default)]
    repo_name: String,
}

fn score_item(item: &SearchItem, q_full: &str, tokens: &[&str]) -> Option<i32> {
    let name = item.name.to_ascii_lowercase();
    let id = item.id.to_ascii_lowercase();
    let desc = item.description.to_ascii_lowercase();
    let author = item.author.to_ascii_lowercase();
    let cat = item.category.to_ascii_lowercase();
    let repo = item.repo_name.to_ascii_lowercase();

    let mut score = 0i32;
    for tok in tokens {
        let mut matched = false;
        if id == *tok || name == *tok {
            score += 120;
            matched = true;
        } else if name.starts_with(tok) || id.starts_with(tok) {
            score += 75;
            matched = true;
        } else if name.contains(tok) {
            score += 50;
            matched = true;
        } else if id.contains(tok) {
            score += 40;
            matched = true;
        } else if cat.contains(tok) {
            score += 30;
            matched = true;
        } else if author.contains(tok) {
            score += 25;
            matched = true;
        } else if repo.contains(tok) {
            score += 15;
            matched = true;
        } else if desc.contains(tok) {
            score += 10;
            matched = true;
        }
        if !matched {
            return None;
        }
    }

    if !q_full.is_empty() && name.contains(q_full) {
        score += 20;
    }
    Some(score)
}

/// Multi-token relevance search across plugin catalog items.
/// Input: `items_json` is a JSON array of `{name, id, description, author, category, repo_name}`.
/// Output: JSON array of matching integer indices sorted by descending relevance.
pub fn search_plugins(query: &str, items_json: &str, limit: usize) -> String {
    let items: Vec<SearchItem> = match serde_json::from_str(items_json) {
        Ok(v) => v,
        Err(_) => return "[]".to_string(),
    };
    let q_norm = query.trim().to_ascii_lowercase();
    if q_norm.is_empty() {
        let max = if limit > 0 { limit.min(items.len()) } else { items.len() };
        let indices: Vec<usize> = (0..max).collect();
        return serde_json::to_string(&indices).unwrap_or_else(|_| "[]".to_string());
    }
    let tokens: Vec<&str> = q_norm.split_whitespace().collect();
    let mut scored: Vec<(usize, i32)> = items
        .iter()
        .enumerate()
        .filter_map(|(idx, item)| score_item(item, &q_norm, &tokens).map(|s| (idx, s)))
        .collect();

    scored.sort_by(|a, b| b.1.cmp(&a.1).then_with(|| a.0.cmp(&b.0)));
    if limit > 0 && scored.len() > limit {
        scored.truncate(limit);
    }
    let out: Vec<usize> = scored.into_iter().map(|(i, _)| i).collect();
    serde_json::to_string(&out).unwrap_or_else(|_| "[]".to_string())
}

#[derive(Serialize, Default)]
struct PluginMetadata {
    id: Option<String>,
    name: Option<String>,
    description: Option<String>,
    author: Option<String>,
    version: Option<String>,
    min_version: Option<String>,
    icon: Option<String>,
    category: Vec<String>,
}

fn unquote_py_value(raw: &str) -> Option<String> {
    let s = raw.trim();
    for q in ["\"\"\"", "\u{0027}\u{0027}\u{0027}", "\"", "'"] {
        if s.len() >= q.len() * 2 && s.starts_with(q) && s.ends_with(q) {
            return Some(s[q.len()..s.len() - q.len()].trim().to_string());
        }
    }
    None
}

fn parse_py_category(raw: &str) -> Vec<String> {
    let s = raw.trim();
    if let Some(single) = unquote_py_value(s) {
        return if single.is_empty() { vec![] } else { vec![single] };
    }
    if (s.starts_with('[') && s.ends_with(']')) || (s.starts_with('(') && s.ends_with(')')) {
        let inner = &s[1..s.len() - 1];
        return inner
            .split(',')
            .filter_map(|part| unquote_py_value(part))
            .filter(|v| !v.is_empty())
            .take(3)
            .collect();
    }
    vec![]
}

/// Fast top-level Python metadata extractor (avoids spawning Chaquopy just to preview a plugin).
pub fn parse_plugin_metadata(source: &str) -> String {
    let mut meta = PluginMetadata::default();
    for line in source.lines().take(200) {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') || !trimmed.starts_with("__") {
            continue;
        }
        let (key, rhs) = match trimmed.split_once('=') {
            Some((k, v)) => (k.trim(), v.trim()),
            None => continue,
        };
        match key {
            "__id__" => meta.id = unquote_py_value(rhs),
            "__name__" => meta.name = unquote_py_value(rhs),
            "__description__" => meta.description = unquote_py_value(rhs),
            "__author__" => meta.author = unquote_py_value(rhs),
            "__version__" => meta.version = unquote_py_value(rhs),
            "__min_version__" => meta.min_version = unquote_py_value(rhs),
            "__icon__" => meta.icon = unquote_py_value(rhs),
            "__category__" => meta.category = parse_py_category(rhs),
            _ => {}
        }
    }
    serde_json::to_string(&meta).unwrap_or_else(|_| "{}".to_string())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_repo_schema_and_entries() {
        let valid_sha = "a".repeat(64);
        let ok = format!(
            r#"{{"schema":1,"plugins":[{{"id":"p1","name":"One","version":"1.0","file":"p1.plugin","sha256":"{valid_sha}","size":123}},{{"id":"p1","name":"Dup","version":"1.0","file":"p2.plugin","sha256":"{valid_sha}","size":123}},{{"id":"bad","name":"Bad","version":"1.0","file":"../evil.plugin","sha256":"{valid_sha}","size":123}}]}}"#
        );
        let res = validate_repo_json(&ok);
        assert!(res.contains(r#""ok":true"#), "{res}");
        assert!(res.contains(r#""plugin_count":1"#), "{res}");
        assert!(res.contains(r#""skipped_count":2"#), "{res}");

        let bad = r#"{"schema":2,"plugins":[]}"#;
        assert!(validate_repo_json(bad).contains(r#""ok":false"#));
    }

    #[test]
    fn ranks_universal_search() {
        let items = r#"[
            {"name":"Chat Utilities","id":"chat_util","description":"helpers","author":"a","category":"Tools","repo_name":"r1"},
            {"name":"Quanta","id":"quanta","description":"AI assistant","author":"b","category":"AI","repo_name":"r2"},
            {"name":"Quanta Helper","id":"q_help","description":"extra for quanta","author":"c","category":"Tools","repo_name":"r1"}
        ]"#;
        let out = search_plugins("quanta", items, 10);
        assert_eq!(out, "[1,2]", "expected exact match first: {out}");
    }

    #[test]
    fn parses_python_metadata() {
        let src = r#"
__id__ = "demo_plugin"
__name__ = "Demo Plugin"
__version__ = "1.2.3"
__category__ = ["Tools", "AI", "Chat", "ExtraIgnored"]
"#;
        let out = parse_plugin_metadata(src);
        assert!(out.contains(r#""id":"demo_plugin""#), "{out}");
        assert!(out.contains(r#""category":["Tools","AI","Chat"]"#), "{out}");
    }
}
