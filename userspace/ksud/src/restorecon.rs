use crate::defs;
use anyhow::Result;
use jwalk::{Parallelism::Serial, WalkDir};
use std::{
    ffi::CString,
    io,
    os::unix::{ffi::OsStrExt, process::CommandExt},
    path::Path,
    process::{Command, Stdio},
};

use anyhow::{Context, Ok};
use extattr::{Flags as XattrFlags, lsetxattr};

pub const SYSTEM_CON: &str = "u:object_r:system_file:s0";
pub const KSU_CON: &str = "u:object_r:ksu_file:s0";
pub const UNLABEL_CON: &str = "u:object_r:unlabeled:s0";

const SELINUX_XATTR: &str = "security.selinux";
const RESTORECON_DIGEST_XATTR: &str = "security.sehash";
const DATA_DIR: &str = "/data";

pub fn lsetfilecon<P: AsRef<Path>>(path: P, con: &str) -> Result<()> {
    lsetxattr(&path, SELINUX_XATTR, con, XattrFlags::empty()).with_context(|| {
        format!(
            "Failed to change SELinux context for {}",
            path.as_ref().display()
        )
    })?;
    Ok(())
}

pub fn lgetfilecon<P: AsRef<Path>>(path: P) -> Result<String> {
    let con = extattr::lgetxattr(&path, SELINUX_XATTR).with_context(|| {
        format!(
            "Failed to get SELinux context for {}",
            path.as_ref().display()
        )
    })?;
    let con = String::from_utf8_lossy(&con);
    Ok(con.to_string())
}

pub fn setsyscon<P: AsRef<Path>>(path: P) -> Result<()> {
    lsetfilecon(path, SYSTEM_CON)
}

pub fn restore_syscon<P: AsRef<Path>>(dir: P) -> Result<()> {
    for dir_entry in WalkDir::new(dir).parallelism(Serial) {
        if let Some(path) = dir_entry.ok().map(|dir_entry| dir_entry.path()) {
            setsyscon(&path)?;
        }
    }
    Ok(())
}

fn restore_syscon_if_unlabeled<P: AsRef<Path>>(dir: P) -> Result<()> {
    for dir_entry in WalkDir::new(dir).parallelism(Serial) {
        if let Some(path) = dir_entry.ok().map(|dir_entry| dir_entry.path())
            && let anyhow::Result::Ok(con) = lgetfilecon(&path)
            && (con == UNLABEL_CON || con.is_empty())
        {
            lsetfilecon(&path, SYSTEM_CON)?;
        }
    }
    Ok(())
}

pub fn restorecon() -> Result<()> {
    lsetfilecon(defs::DAEMON_PATH, KSU_CON)?;
    restore_syscon_if_unlabeled(defs::MODULE_DIR)?;
    Ok(())
}

/// Mark `/data` as already checked by Android's `restorecon`.
///
/// On boot, init runs `restorecon --recursive /data` and skips it if the `security.sehash` of
/// `/data` matches the current `file_contexts`. But it only saves this digest if nothing failed
/// at all. init is not allowed to relabel `system_file`, which modules need, so one module is
/// enough to make it check all of /data again on every boot.
///
/// Our post-fs-data is appended to init.rc, so init has just finished that check and relabeled
/// everything it can. Save the digest for it. It changes along with `file_contexts`, so init
/// still checks everything again after an update.
///
/// The digest depends on the path and `file_contexts`, but not on the directory's content.
/// So let the system's restorecon calculate it for an empty directory which is mounted over
/// `/data` in a private mount namespace, and copy it to the real one.
pub fn mark_data_checked() -> Result<()> {
    use rustix::mount::{MountPropagationFlags, mount_bind, mount_change};

    let dir = tempfile::tempdir_in(defs::WORKING_DIR)?;
    let source = CString::new(dir.path().as_os_str().as_bytes())?;
    let target = CString::new(DATA_DIR)?;

    let mut command = Command::new("/system/bin/restorecon");
    command
        .arg("-R")
        .arg(DATA_DIR)
        .stdin(Stdio::null())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    // SAFETY: The closure only does system calls and doesn't allocate. If one of them fails,
    // restorecon is not executed, so it never sees the real directory.
    unsafe {
        command.pre_exec(move || {
            if libc::unshare(libc::CLONE_NEWNS) != 0 {
                return Err(io::Error::last_os_error());
            }
            mount_change(
                c"/",
                MountPropagationFlags::PRIVATE | MountPropagationFlags::REC,
            )?;
            mount_bind(source.as_c_str(), target.as_c_str())?;
            io::Result::Ok(())
        });
    }
    let status = command.status().context("Failed to run restorecon")?;
    anyhow::ensure!(status.success(), "restorecon exited with {status}");

    // Android versions before 10 don't have this digest
    let anyhow::Result::Ok(digest) = extattr::lgetxattr(dir.path(), RESTORECON_DIGEST_XATTR) else {
        return Ok(());
    };
    lsetxattr(
        DATA_DIR,
        RESTORECON_DIGEST_XATTR,
        &digest,
        XattrFlags::empty(),
    )
    .context("Failed to save the restorecon digest")?;
    Ok(())
}

/// Make init check all of `/data` again on the next boot.
pub fn unmark_data_checked() -> Result<()> {
    match extattr::lremovexattr(DATA_DIR, RESTORECON_DIGEST_XATTR) {
        Err(e) if e.0 != libc::ENODATA => Err(e).context("Failed to remove the restorecon digest"),
        _ => Ok(()),
    }
}
