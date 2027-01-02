//! selinux_hide deny override list.
//!
//! The list is persisted at `defs::SELINUX_HIDE_DENY_PATH`, one edge per line
//! (`stype ttype class perm`), and re-applied to the kernel at post-fs-data.
//! The kernel payload encodes each edge as four `[u32 len][len bytes][\0]`
//! strings: source type, target type, class name, permission name.

#![allow(clippy::missing_errors_doc)]

use crate::{defs, ksucalls, utils};
use anyhow::{Context, Result, bail};
use log::info;
use std::path::Path;

/// Maximum number of entries the kernel accepts in one SET.
const MAX_ENTRIES: usize = 64;

fn deny_path() -> &'static Path {
    Path::new(defs::SELINUX_HIDE_DENY_PATH)
}

fn read_lines() -> Result<Vec<String>> {
    let path = deny_path();
    if !path.exists() {
        return Ok(Vec::new());
    }
    let content = std::fs::read_to_string(path).with_context(|| format!("Failed to read {}", path.display()))?;
    Ok(content.lines().map(str::to_string).collect())
}

fn write_lines(lines: &[String]) -> Result<()> {
    let path = deny_path();
    utils::ensure_dir_exists(defs::WORKING_DIR)?;

    let mut content = String::new();
    for line in lines {
        content.push_str(line);
        content.push('\n');
    }
    std::fs::write(path, content).with_context(|| format!("Failed to write {}", path.display()))?;
    Ok(())
}

fn validate_edge(stype: &str, ttype: &str, class: &str, perm: &str) -> Result<()> {
    for (name, value) in [
        ("stype", stype),
        ("ttype", ttype),
        ("class", class),
        ("perm", perm),
    ] {
        if value.is_empty() || value.contains(char::is_whitespace) {
            bail!("Invalid {name}: {value:?}");
        }
    }
    Ok(())
}

/// Encode one edge as four `[u32 len][len bytes][\0]` strings.
fn encode_edge(payload: &mut Vec<u8>, stype: &str, ttype: &str, class: &str, perm: &str) -> Result<()> {
    for value in [stype, ttype, class, perm] {
        let len = u32::try_from(value.len()).context("deny override name too long to encode")?;
        payload.extend_from_slice(&len.to_ne_bytes());
        payload.extend_from_slice(value.as_bytes());
        payload.push(0);
    }
    Ok(())
}

/// Send the current persisted list to the kernel. An empty list clears it.
pub fn apply() -> Result<()> {
    let lines = read_lines()?;

    let mut payload = Vec::new();
    let mut count = 0usize;
    for line in &lines {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        let mut fields = trimmed.split_whitespace();
        let (Some(stype), Some(ttype), Some(class), Some(perm)) =
            (fields.next(), fields.next(), fields.next(), fields.next())
        else {
            bail!("Invalid deny override line: {trimmed:?}");
        };
        if fields.next().is_some() {
            bail!("Invalid deny override line: {trimmed:?}");
        }
        validate_edge(stype, ttype, class, perm)?;

        if count >= MAX_ENTRIES {
            bail!("deny override list exceeds {MAX_ENTRIES} entries");
        }
        encode_edge(&mut payload, stype, ttype, class, perm)?;
        count += 1;
    }

    let applied = ksucalls::set_selinux_hide_deny(&payload)?;
    info!("selinux_hide deny override applied: {applied}");
    Ok(())
}

pub fn deny_add(stype: &str, ttype: &str, class: &str, perm: &str) -> Result<()> {
    validate_edge(stype, ttype, class, perm)?;

    let edge = format!("{stype} {ttype} {class} {perm}");
    let mut lines = read_lines()?;
    lines.retain(|line| line.trim() != edge);
    if lines.len() >= MAX_ENTRIES {
        bail!("deny override list exceeds {MAX_ENTRIES} entries");
    }
    lines.push(edge);
    write_lines(&lines)?;
    apply()
}

pub fn deny_remove(stype: &str, ttype: &str, class: &str, perm: &str) -> Result<()> {
    validate_edge(stype, ttype, class, perm)?;

    let edge = format!("{stype} {ttype} {class} {perm}");
    let mut lines = read_lines()?;
    let before = lines.len();
    lines.retain(|line| line.trim() != edge);
    if lines.len() == before {
        info!("deny override edge not present: {edge}");
    }
    write_lines(&lines)?;
    apply()
}

pub fn deny_list() -> Result<()> {
    for line in read_lines()? {
        let trimmed = line.trim();
        if trimmed.is_empty() || trimmed.starts_with('#') {
            continue;
        }
        println!("{trimmed}");
    }
    Ok(())
}

pub fn deny_clear() -> Result<()> {
    write_lines(&[])?;
    apply()
}

pub fn deny_apply() -> Result<()> {
    apply()
}