#!/usr/bin/env bash
# Apply the SUSFS 4.19 patch + inline hooks shipped in the kernel tree root.
# Run from the kernel root AFTER KernelSU-Next is linked at drivers/kernelsu and BEFORE prepare_kernel.py.
set -eo pipefail
test -f Makefile && test -f susfs_patch_to_4.19.patch && test -f susfs_inline_hook_patches.sh
test -f drivers/kernelsu/Kbuild
: "${SUSFS_VARIANT_TAG:=non-gki}" "${SUSFS_EXPECT_SERIES:=v2.4.}"
: "${GITHUB_ENV:=/dev/null}"
export GITHUB_WORKSPACE="$(cd .. && pwd)"
cp susfs_patch_to_4.19.patch susfs_inline_hook_patches.sh ..
mkdir -p ../glue
cat > ../glue/fix_rejects.py <<'FIX_REJECTS_PY_EOF'
#!/usr/bin/env python3
"""Finish the SUSFS 4.19 patch (v2.4.0) on a tree that is slightly different from the one
the patch was made on.

Only a few known hunks are re-applied here (include / declaration hunks and one anchored
hunk that hooks the mount allocator vfs_create_mount(): LunarKnight has the fs_context mount API
backported, so alloc_vfsmnt() lives there and not in vfs_kern_mount()). Every rejected hunk is classified by its own content, not by a
counter or by a marker that may also come from another hunk (v2.4.0 uses the label
`bypass_orig_flow:` in several functions of fs/namespace.c). Any hunk that is not known
aborts the build and prints the hunk.
Run from the kernel root right after `patch -p1`.
"""
import os, re, subprocess, sys


def die(m):
    print("::error::" + m)
    sys.exit(1)


def rd(p):
    with open(p, encoding="utf-8") as f:
        return f.read()


def wr(p, s):
    with open(p, "w", encoding="utf-8") as f:
        f.write(s)


def once(s, old, new, what):
    n = s.count(old)
    if n != 1:
        die(f"{what}: anchor {old.strip()[:60]!r} found {n} times (need 1)")
    return s.replace(old, new)


INC_DEF = "#ifdef CONFIG_KSU_SUSFS\n#include <linux/susfs_def.h>\n#endif // #ifdef CONFIG_KSU_SUSFS\n"

# A new (non-clone) mount gets its struct mount in vfs_create_mount() on this tree (fs_context API,
# same place as the official SUSFS 5.4 patch). The hunk of the 4.19 patch that targets vfs_kern_mount()
# therefore has to be re-applied there.
MNT_SITE_RE = (r"(?m)^struct vfsmount \*vfs_create_mount\(struct fs_context \*fc\)\n"
               r"\{\n(.*?)^\}\n")
ALLOC_RE = (r"\tmnt = alloc_vfsmnt\((?P<arg>[^;\n]+)\);\n"
            r"\tif \(!mnt\)\n\t\treturn ERR_PTR\(-ENOMEM\);\n")


def mnt_alloc_site(s):
    """-> (function name, regex match of its body)."""
    m = re.search(MNT_SITE_RE, s, re.S)
    if not m or "alloc_vfsmnt(" not in m.group(1):
        die("fs/namespace.c: vfs_create_mount() with alloc_vfsmnt() not found (tree without fs_context mount API?)")
    return "vfs_create_mount", m
# ---- re-appliers: idempotent, each one checks its own result in its own scope ------------
def fix_ns_include():
    p = "fs/namespace.c"
    s = rd(p)
    if "<linux/susfs_def.h>" in s:
        return
    s = once(s, '#include "pnode.h"\n', INC_DEF + '\n#include "pnode.h"\n', p)
    s = once(s, '#include "internal.h"\n',
             '#include "internal.h"\n\n'
             '#ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n'
             'extern bool susfs_is_current_ksu_domain(void);\n'
             'extern struct static_key_true susfs_is_sdcard_android_data_not_decrypted;\n\n'
             '#define CL_COPY_MNT_NS BIT(25) /* used by copy_mnt_ns() */\n\n'
             '#endif // #ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n', p)
    wr(p, s)


def fix_ns_mount_alloc():
    p = "fs/namespace.c"
    s = rd(p)
    fn, m = mnt_alloc_site(s)
    body = m.group(1)
    if "susfs_alloc_non_unshare_ksu_vfsmnt" in body:
        return
    am = list(re.finditer(ALLOC_RE, body))
    if len(am) != 1:
        die(f"{p}: {fn}(): alloc_vfsmnt() anchor not found ({len(am)} matches)")
    arg = am[0].group("arg")                       # "name" or 'fc->source ?: "none"'
    sus_arg = arg if "?:" in arg else arg + ' ?: "none"'
    new = ("#ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n"
           "\t// - We will just stop checking for ksu process if /sdcard/Android is accessible,\n"
           "\t//   for the sake of performance\n"
           "\tif (static_branch_unlikely(&susfs_is_sdcard_android_data_not_decrypted)) {\n"
           "\t\tif (susfs_is_current_ksu_domain()) {\n"
           f"\t\t\tmnt = susfs_alloc_non_unshare_ksu_vfsmnt({sus_arg});\n"
           "\t\t\tgoto bypass_orig_flow;\n"
           "\t\t}\n"
           "\t}\n"
           "#endif // #ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n\n"
           f"\tmnt = alloc_vfsmnt({arg});\n\n"
           "#ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n"
           "bypass_orig_flow:\n"
           "#endif // #ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n"
           "\tif (!mnt)\n\t\treturn ERR_PTR(-ENOMEM);\n")
    body = body[:am[0].start()] + new + body[am[0].end():]
    s = s[:m.start(1)] + body + s[m.end(1):]
    wr(p, s)
    print(f"  mount allocation hook placed in {fn}()")
def fix_cmdline():
    p = "fs/proc/cmdline.c"
    s = rd(p)
    if "susfs_spoof_cmdline_or_bootconfig" in s:
        return
    s = once(s, "static int cmdline_proc_show(struct seq_file *m, void *v)\n{\n",
             "#ifdef CONFIG_KSU_SUSFS_SPOOF_CMDLINE_OR_BOOTCONFIG\n"
             "extern struct static_key_false susfs_is_fake_cmdline_or_bootconfig_buffer_set;\n"
             "extern void susfs_spoof_cmdline_or_bootconfig(struct seq_file *m);\n"
             "#endif\n\n"
             "static int cmdline_proc_show(struct seq_file *m, void *v)\n{\n"
             "#ifdef CONFIG_KSU_SUSFS_SPOOF_CMDLINE_OR_BOOTCONFIG\n"
             "\tif (static_branch_likely(&susfs_is_fake_cmdline_or_bootconfig_buffer_set)) {\n"
             "\t\tsusfs_spoof_cmdline_or_bootconfig(m);\n"
             "\t\tseq_putc(m, '\\n');\n"
             "\t\treturn 0;\n"
             "\t}\n"
             "#endif\n", p)
    wr(p, s)


def fix_task_mmu_include():
    p = "fs/proc/task_mmu.c"
    s = rd(p)
    if "<linux/susfs_def.h>" in s:
        return
    inc = ("#if defined(CONFIG_KSU_SUSFS_SUS_KSTAT) || defined(CONFIG_KSU_SUSFS_SUS_MAP) || defined(CONFIG_KSU_SUSFS_OPEN_REDIRECT)\n"
           "#include <linux/susfs_def.h>\n"
           "#endif // #if defined(CONFIG_KSU_SUSFS_SUS_KSTAT) || defined(CONFIG_KSU_SUSFS_SUS_MAP) || defined(CONFIG_KSU_SUSFS_OPEN_REDIRECT)\n")
    s = once(s, "#include <asm/elf.h>\n", inc + "\n#include <asm/elf.h>\n", p)
    wr(p, s)


def fix_super_include():
    p = "fs/super.c"
    s = rd(p)
    if "<linux/susfs_def.h>" in s:
        return
    s = once(s, '#include "internal.h"\n',
             INC_DEF + '#include "internal.h"\n\n'
             '#ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n'
             'extern bool susfs_is_current_ksu_domain(void);\n'
             'extern struct static_key_true susfs_is_sdcard_android_data_not_decrypted;\n'
             '#endif // #ifdef CONFIG_KSU_SUSFS_SUS_MOUNT\n', p)
    wr(p, s)


# LunarKnight has its own FAKE_UNAME block inside newuname() (bpfloader/netd see a 6.x release), so the
# context of the SUSFS uname hunk (memcpy -> up_read) no longer matches. The SUSFS hook goes where the
# patch puts it, right after the memcpy of utsname(); the vendor block stays after it, so the
# fake release for those daemons still wins over a SUSFS spoof.
NEWUNAME_DECL = ("#ifdef CONFIG_KSU_SUSFS_SPOOF_UNAME\n"
                 "extern struct static_key_false susfs_is_uname_spoof_buffer_set;\n"
                 "extern void susfs_spoof_uname(struct new_utsname* tmp);\n"
                 "#endif\n")
NEWUNAME_HOOK = ("#ifdef CONFIG_KSU_SUSFS_SPOOF_UNAME\n"
                 "\tif (static_branch_likely(&susfs_is_uname_spoof_buffer_set))\n"
                 "\t\tsusfs_spoof_uname(&tmp);\n"
                 "#endif\n")
NEWUNAME_RE = r"(?ms)^SYSCALL_DEFINE1\(newuname, struct new_utsname __user \*, name\)\n\{\n.*?^\}\n"


def newuname_body(s):
    m = re.search(NEWUNAME_RE, s)
    if not m:
        die("kernel/sys.c: SYSCALL_DEFINE1(newuname) not found")
    return m


def fix_newuname():
    p = "kernel/sys.c"
    s = rd(p)
    if "susfs_spoof_uname(&tmp)" in newuname_body(s).group(0):
        return
    head = "SYSCALL_DEFINE1(newuname, struct new_utsname __user *, name)\n{\n"
    s = once(s, head, NEWUNAME_DECL + head, p)
    m = newuname_body(s)
    body = m.group(0)
    anchor = "\tmemcpy(&tmp, utsname(), sizeof(tmp));\n"
    if body.count(anchor) != 1:
        die(f"{p}: newuname(): memcpy anchor found {body.count(anchor)} times (need 1)")
    if body.index(anchor) > body.index("up_read(&uts_sem);"):
        die(f"{p}: newuname(): memcpy is after up_read (function layout changed)")
    body = body.replace(anchor, anchor + NEWUNAME_HOOK)
    wr(p, s[:m.start()] + body + s[m.end():])


# scripts/kallsyms.c (host tool, build-time hiding of KernelSU/SUSFS symbols, SUSFS_HIDE_KSU_SUSFS_SYMBOLS):
# LunarKnight's tool is newer than the stock 4.19 one the patch was made on (is_ignored_symbol() exists, symbol_valid()
# is elsewhere), so `patch` fuzzes the symbol_valid() hunk into the WRONG function. That section is cut out of the
# patch before `patch` runs (see the workflow step) and applied here by structure instead. The exact-name table
# is taken from the patch itself; on top of it every name containing ksu_ / susfs / nomount / kernelsu is hidden, so
# symbols of the KernelSU-Next legacy driver, the glue and NoMount that the table does not know are hidden too.
def apply_kallsyms_tool():
    p = "scripts/kallsyms.c"
    s = rd(p)
    if "ksu_susfs_symbol_hide" in s:
        die(p + ": already patched")
    sec = rd(os.environ["KALLSYMS_SECTION"])
    names = re.findall(r'(?m)^\+\t\t"([^"\n]+)",$', sec)
    if len(names) < 100 or len(set(names)) != len(names):
        die("scripts/kallsyms.c: symbol table in the SUSFS patch looks wrong (%d names)" % len(names))
    table = ("/* KernelSU / SUSFS / NoMount symbols removed from kallsyms at build time (--ksu-susfs-symbol-hide).\n"
             " * Exact names come from the SUSFS patch; ksu_susfs_hidden() adds the name patterns. */\n"
             "static const char * const ksu_susfs_names[] = {\n"
             + "".join('\t"%s",\n' % n for n in names) + "\tNULL\n};\n\n"
             "static int ksu_susfs_hidden(const char *name)\n{\n"
             "\tconst char * const *p;\n\n"
             "\tfor (p = ksu_susfs_names; *p; p++)\n"
             "\t\tif (!strcmp(name, *p))\n\t\t\treturn 1;\n"
             '\treturn strstr(name, "ksu_") || strstr(name, "susfs") ||\n'
             '\t       strstr(name, "nomount") || strstr(name, "kernelsu");\n}\n\n')
    s = once(s, "static void usage(void)\n{\n", "static int ksu_susfs_symbol_hide;\n\nstatic void usage(void)\n{\n", p)
    s = once(s, '"[--base-relative] < in.map > out.S\\n"', '"[--base-relative] [--ksu-susfs-symbol-hide] < in.map > out.S\\n"', p)
    s = once(s, "static int symbol_valid(const struct sym_entry *s)\n{\n\tconst char *name = sym_name(s);\n",
             table + "static int symbol_valid(const struct sym_entry *s)\n{\n\tconst char *name = sym_name(s);\n\n"
             "\tif (ksu_susfs_symbol_hide && ksu_susfs_hidden(name))\n\t\treturn 0;\n", p)
    s = once(s, '\t\t\tif(strcmp(argv[i], "--all-symbols") == 0)\n\t\t\t\tall_symbols = 1;\n',
             '\t\t\tif(strcmp(argv[i], "--all-symbols") == 0)\n\t\t\t\tall_symbols = 1;\n'
             '\t\t\telse if (strcmp(argv[i], "--ksu-susfs-symbol-hide") == 0)\n\t\t\t\tksu_susfs_symbol_hide = 1;\n', p)
    wr(p, s)
    print("  kallsyms host tool patched (%d exact names + patterns)" % len(names))


INC_HUNK = r"(?m)^\+#include <linux/susfs_def\.h>"
KNOWN = {
    "kernel/sys.c": [(r"susfs_spoof_uname", fix_newuname)],
    "fs/namespace.c": [(INC_HUNK, fix_ns_include),
                       (r"(?m)^\+.*susfs_alloc_non_unshare_ksu_vfsmnt\((?:name|fc->source)", fix_ns_mount_alloc)],
    "fs/proc/cmdline.c": [(r"susfs_spoof_cmdline_or_bootconfig", fix_cmdline)],
    "fs/proc/task_mmu.c": [(INC_HUNK, fix_task_mmu_include)],
    "fs/super.c": [(INC_HUNK, fix_super_include)],
}

rejs = subprocess.run(["find", ".", "-name", "*.rej"], capture_output=True, text=True).stdout.split()
rejs = sorted(p[2:-4] if p.startswith("./") else p[:-4] for p in rejs)
print("rejected files:", rejs or "none")

for f in rejs:
    if f not in KNOWN:
        print(rd(f + ".rej"))
        die(f"unexpected reject in {f}")
    hunks = [h for h in re.split(r"(?m)^(?=@@ )", rd(f + ".rej")) if h.startswith("@@ ")]
    todo = []
    for h in hunks:
        for pat, fn in KNOWN[f]:
            if re.search(pat, h):
                if fn not in todo:
                    todo.append(fn)
                break
        else:
            print(h)
            die(f"{f}: rejected hunk is not one of the known ones (see above)")
    for fn in todo:
        fn()
        print(f"re-applied {fn.__name__} ({f})")
    os.remove(f + ".rej")
    if os.path.exists(f + ".orig"):
        os.remove(f + ".orig")

# Dua varian fitur HIDE_KSU_SUSFS_SYMBOLS, tergantung patch:
#   build   : patch mengubah scripts/kallsyms.c + scripts/link-vmlinux.sh (simbol dibuang dari tabel kallsyms saat link)
#   runtime : patch mengubah kernel/kallsyms.c (s_show() menyaring /proc/kallsyms); filternya diperluas di bawah
HIDE_MODE = os.environ["SUSFS_HIDE_MODE"]
def extend_runtime_filter():
    p = "kernel/kallsyms.c"
    s = rd(p)
    # filter bawaan SUSFS hanya cocok di AWAL nama; simbol seperti setup_ksu_cred / anon_ksu_ioctl /
    # is_task_ksu_domain / do_ksu_adb_root_handle_execve lolos, begitu juga simbol driver NoMount
    s = once(s, '\t\tif (susfs_starts_with(iter->name, "ksu_") ||\n',
             '\t\tif (strstr(iter->name, "_ksu_") ||\n\t\t\tstrstr(iter->name, "nomount") ||\n'
             '\t\t\tsusfs_starts_with(iter->name, "ksu_") ||\n', p)
    if "#include <linux/string.h>" not in s:
        s = once(s, "#include <linux/compiler.h>\n", "#include <linux/compiler.h>\n#include <linux/string.h>\n", p)
    wr(p, s)
    print("  kernel/kallsyms.c runtime filter extended")
if HIDE_MODE == "build":
    apply_kallsyms_tool()
elif HIDE_MODE == "runtime":
    extend_runtime_filter()
else:
    die("SUSFS_HIDE_MODE must be build or runtime")

# ---- final consistency check (each marker is checked in its own scope) ------------------
ns = rd("fs/namespace.c")
for m in ("<linux/susfs_def.h>", "#define CL_COPY_MNT_NS", "susfs_alloc_non_unshare_ksu_vfsmnt(const char *name)",
          "susfs_alloc_unshare_ksu_vfsmnt(const char *name, int old_mnt_id)"):
    if m not in ns:
        die(f"fs/namespace.c: missing {m!r} after fix")
fn, mm = mnt_alloc_site(ns)
for m in ("susfs_alloc_non_unshare_ksu_vfsmnt(", "susfs_is_current_ksu_domain()", "bypass_orig_flow:", "alloc_vfsmnt("):
    if m not in mm.group(1):
        die(f"fs/namespace.c: {fn}() is missing {m!r} after fix")
if mm.group(1).index("bypass_orig_flow:") < mm.group(1).index("alloc_vfsmnt("):
    die(f"fs/namespace.c: {fn}(): bypass_orig_flow label is before alloc_vfsmnt()")
if "susfs_is_current_ksu_domain()" not in re.search(r"(?m)^static int mnt_alloc_group_id\(.*?^\}\n", ns, re.S | re.M).group(0):
    die("fs/namespace.c: mnt_alloc_group_id() hunk missing")
sysc = rd("kernel/sys.c")
nu = newuname_body(sysc).group(0)
if "susfs_spoof_uname(&tmp)" not in nu or nu.index("susfs_spoof_uname(&tmp)") > nu.index("up_read(&uts_sem)") \
        or nu.index("susfs_spoof_uname(&tmp)") < nu.index("memcpy(&tmp, utsname()"):
    die("kernel/sys.c: SUSFS uname hook is not between memcpy() and up_read() in newuname()")
if "extern void susfs_spoof_uname(struct new_utsname* tmp);" not in sysc:
    die("kernel/sys.c: susfs_spoof_uname declaration missing")
# hunk yang diterima `patch` dengan fuzz: pastikan mendarat di dalam fungsi yang benar
def in_func(path, start_re, needle):
    s = rd(path)
    m = re.search(start_re + r".*?^\}\n", s, re.S | re.M)
    if not m or needle not in m.group(0):
        die(f"{path}: '{needle}' is not inside the function matched by {start_re}")


in_func("mm/memory.c", r"^int __access_remote_vm\(", "SUSFS_IS_INODE_SUS_MAP(file_inode(vma->vm_file))")
in_func("fs/proc/task_mmu.c", r"^show_map_vma\(", "susfs_open_redirect_spoof_show_map_vma_srcu(")
checks = {
    "fs/Makefile": ["obj-$(CONFIG_KSU_SUSFS) += susfs.o"],
    "fs/proc/cmdline.c": ["susfs_spoof_cmdline_or_bootconfig"],
    "fs/proc/task_mmu.c": ["<linux/susfs_def.h>"],
    "fs/super.c": ["<linux/susfs_def.h>", "susfs_is_current_ksu_domain"],
}
for f, marks in checks.items():
    s = rd(f)
    for m in marks:
        if m not in s:
            die(f"{f}: missing {m!r} after fix")
if HIDE_MODE == "runtime":
    kk = rd("kernel/kallsyms.c")
    if 'strstr(iter->name, "_ksu_")' not in kk or 'strstr(iter->name, "nomount")' not in kk:
        die("kernel/kallsyms.c: extended hide filter missing")
ks = rd("scripts/kallsyms.c") if HIDE_MODE == "build" else ""
if HIDE_MODE == "build":
    sv = re.search(r"(?ms)^static int symbol_valid\(.*?^\}\n", ks)
    if not sv or "ksu_susfs_hidden(name)" not in sv.group(0):
        die("scripts/kallsyms.c: hide check is not inside symbol_valid()")
    iv = re.search(r"(?ms)^static bool is_ignored_symbol\(.*?^\}\n", ks)
    if iv and "ksu_susfs" in iv.group(0):
        die("scripts/kallsyms.c: hide check landed in is_ignored_symbol()")
    if '--ksu-susfs-symbol-hide' not in ks or ks.count("ksu_susfs_symbol_hide = 1") != 1:
        die("scripts/kallsyms.c: option parsing missing")
    lv = rd("scripts/link-vmlinux.sh")
    if "--ksu-susfs-symbol-hide" not in lv:
        die("scripts/link-vmlinux.sh: --ksu-susfs-symbol-hide missing (SUSFS hunk not applied)")
print("SUSFS patch completed (rejects re-applied: %s)" % (", ".join(rejs) or "none"))
FIX_REJECTS_PY_EOF
# scripts/kallsyms.c is applied by structure in fix_rejects.py (a plain `patch` fuzzes it into the wrong function)
# Patch varian "build" punya bagian scripts/kallsyms.c (dipotong di sini); varian "runtime" (patch di root repo
# LunarKnight) tidak punya, tetapi harus punya kernel/kallsyms.c. Selain itu patch ditolak.
HIDE_MODE="$(python3 - ../susfs_patch_to_4.19.patch ../susfs_patch_main.patch ../susfs_kallsyms_section.patch <<'SPLIT_PATCH_EOF'
import re, sys
src, main, ks = sys.argv[1:]
parts = re.split(r"(?m)^(?=diff --git )", open(src, encoding="utf-8").read())
tool = [p for p in parts if p.startswith("diff --git a/scripts/kallsyms.c ")]
rt = [p for p in parts if p.startswith("diff --git a/kernel/kallsyms.c ")]
if len(tool) == 1 and not rt:
    open(main, "w", encoding="utf-8").write("".join(p for p in parts if p is not tool[0]))
    open(ks, "w", encoding="utf-8").write(tool[0])
    print("build")
elif not tool and len(rt) == 1:
    open(main, "w", encoding="utf-8").write("".join(parts))
    open(ks, "w", encoding="utf-8").write("")
    print("runtime")
else:
    sys.exit("::error::patch SUSFS harus punya tepat satu dari scripts/kallsyms.c (build) atau kernel/kallsyms.c (runtime): %d/%d" % (len(tool), len(rt)))
SPLIT_PATCH_EOF
)"
echo "SUSFS_HIDE_MODE=$HIDE_MODE" >> "$GITHUB_ENV"
export SUSFS_HIDE_MODE="$HIDE_MODE"
echo "hide-symbols SUSFS: varian $HIDE_MODE"
set +e
patch -p1 --no-backup-if-mismatch < ../susfs_patch_main.patch 2>&1 | tee ../patch.log
set -e
# `patch` is allowed to reject hunks (fix_rejects.py re-applies the known ones), but every
# other failure mode (file missing, already applied, corrupt patch) must stop the build here
if grep -qE 'No file to patch|Skipping patch|Reversed \(or previously applied\)|malformed patch|can.t find file' ../patch.log; then
  echo "::error::patch gagal bukan karena hunk ditolak (file tidak ada / sudah terpasang / patch rusak):"
  grep -nE 'No file to patch|Skipping patch|Reversed \(or previously applied\)|malformed patch|can.t find file' ../patch.log
  exit 1
fi
# `patch` menerima hunk dengan fuzz (konteks sebagian diabaikan); di tree vendor itu bisa mendarat di fungsi yang
# salah tanpa error. Tiga hunk ini sudah diperiksa manual (tempatnya benar) dan isinya dicek lagi oleh
# fix_rejects.py; fuzz di file lain = tree bergeser, berhenti supaya hunk-nya diperiksa dulu.
FUZZY="$(awk '/^patching file/{f=$3} /succeeded at .* with fuzz/{print f": "$0}' ../patch.log)"
if [ -n "$FUZZY" ]; then
  echo "hunk dengan fuzz:"; echo "$FUZZY"
  UNKNOWN="$(printf '%s\n' "$FUZZY" | grep -vE '^(fs/Makefile|fs/proc/task_mmu\.c|mm/memory\.c): ' || true)"
  if [ -n "$UNKNOWN" ]; then
    echo "::error::hunk dengan fuzz di file yang belum pernah diperiksa:"; echo "$UNKNOWN"; exit 1
  fi
fi
KALLSYMS_SECTION="$GITHUB_WORKSPACE/susfs_kallsyms_section.patch" python3 ../glue/fix_rejects.py
test -z "$(find . -name '*.rej')" || { echo "::error::masih ada hunk yang ditolak"; exit 1; }
grep -q 'CONFIG_KSU_SUSFS) += susfs.o' fs/Makefile
test -f include/linux/susfs.h && test -f include/linux/susfs_def.h
# tampilan varian SUSFS di manager (input susfs_variant): gki -> "GKI", non-gki -> "NON-GKI"
case "$SUSFS_VARIANT_TAG" in
  gki)        SV="GKI" ;;
  non-gki)    SV="NON-GKI" ;;
  *) echo "::error::susfs_variant harus gki atau non-gki"; exit 1 ;;
esac
sed -i "s/\"NON-GKI\"/\"$SV\"/g" include/linux/susfs.h
sed -i -E 's/(define SUSFS_VARIANT )"[^"]*"/\1"'"$SV"'"/' include/linux/susfs.h
if [ "$SV" != "NON-GKI" ] && grep -rq 'NON-GKI' include/linux/susfs.h fs/susfs.c; then echo "::error::teks NON-GKI masih ada"; exit 1; fi
grep -q "define SUSFS_VARIANT \"$SV\"" include/linux/susfs.h || { echo "::error::SUSFS_VARIANT tidak berubah"; exit 1; }
echo "SUSFS_VARIANT_SHOWN=$SV" >> "$GITHUB_ENV"
echo "varian SUSFS: $SV"
SUSFS_VER="$(sed -n 's/^#define SUSFS_VERSION "\(.*\)"/\1/p' include/linux/susfs.h | head -n1)"
[ -n "$SUSFS_VER" ] || { echo "::error::SUSFS_VERSION tidak terbaca dari susfs.h"; exit 1; }
case "$SUSFS_VER" in "$SUSFS_EXPECT_SERIES"*) ;; *) echo "::error::versi SUSFS di patch = $SUSFS_VER, glue ini dibuat untuk seri $SUSFS_EXPECT_SERIES.x"; exit 1;; esac
echo "SUSFS_VER=$SUSFS_VER" >> "$GITHUB_ENV"
echo "SUSFS versi dari patch: $SUSFS_VER"

bash ../susfs_inline_hook_patches.sh | tee ../hook.log
for f in fs/exec.c fs/open.c fs/read_write.c fs/stat.c drivers/input/input.c \
         security/selinux/hooks.c kernel/reboot.c kernel/sys.c; do
  grep -q "$f Patched" ../hook.log || { echo "::error::hook gagal di $f"; exit 1; }
done
# skrip hook hanya mencetak peringatan (tidak berhenti) kalau satu file gagal / dilewati; di sini dibuat fatal
if grep -E 'patch failed|Warning: .* contains KernelSU' ../hook.log; then
  echo "::error::skrip hook melaporkan kegagalan / file yang dilewati (baris di atas)"; exit 1
fi
# skrip hook mencetak "Patched!" juga untuk kasus yang tidak benar-benar terpasang, jadi isi kodenya diperiksa
must() { grep -qF -- "$2" "$1" || { echo "::error::hook tidak terpasang di $1: $2"; exit 1; }; }
must fs/exec.c         'is_su_session = !ksu_handle_execveat_sucompat(&fd, &filename, &argv, &envp, &flags);'
must fs/exec.c         '(void)ksu_handle_post_execveat_sucompat(&fd, &filename, &argv, &envp, &flags, &retval);'
must fs/open.c         'ksu_handle_faccessat(&dfd, &fname, &mode, NULL);'
must fs/read_write.c   'ksu_handle_sys_read(fd);'
must fs/stat.c         'ksu_handle_stat(&dfd, &fname, &flags);'
must fs/stat.c         'ksu_handle_vfs_fstat(fd, &stat->size);'
must drivers/input/input.c 'ksu_handle_input_handle_event(&type, &code, &value);'
must security/selinux/hooks.c 'security_secctx_to_secid("u:r:su:s0"'
must kernel/reboot.c   'ksu_handle_sys_reboot(magic1, magic2, cmd, &arg);'
must kernel/sys.c      'if (ksu_handle_setresuid(ruid, euid, suid)) {'
# jalur ksud / init.rc (exec penuh) selain jalur sucompat di atas
must fs/exec.c         'is_su_session = !ksu_handle_execveat(&fd, &filename, &argv, &envp, &flags);'
# glue su->sh (susfs_ksu_handle_faccessat/stat) tidak mengecek allowlist sendiri: hook-nya HARUS sudah
# dibungkus cek uid, kalau tidak app tanpa grant bisa access()/stat() ke su dan sukses
must fs/open.c         'if (unlikely(__ksu_is_allow_uid_for_current(current_uid().val)))'
must fs/stat.c         'if (unlikely(__ksu_is_allow_uid_for_current(current_uid().val)))'
# filename_lookup() harus non-static (dipakai hook di fs/open.c dan fs/stat.c lewat extern)
grep -q '^int filename_lookup(' fs/namei.c || { echo "::error::filename_lookup() di fs/namei.c masih static"; exit 1; }
# the hook script writes pr_info("...()\\n") into kernel/sys.c, which prints a literal backslash-n
# (the glue step renames ksu_handle_setresuid -> susfs_ksu_handle_setresuid later, so match without prefix)
sed -i 's|handle_setresuid()\\\\n");|handle_setresuid()\\n");|' kernel/sys.c
grep -qF 'handle_setresuid()\n");' kernel/sys.c || { echo "::error::pr_info di kernel/sys.c tidak terkoreksi"; exit 1; }
if grep -qF 'handle_setresuid()\\n' kernel/sys.c; then echo "::error::masih ada backslash ganda di kernel/sys.c"; exit 1; fi

# KernelSU module preinit: the 4.19 SUSFS patch has no caller for it (the kprobe path that
# normally runs it is compiled out in SUSFS builds). Swap the runner in for PID 1's
# "/system/bin/init selinux_setup" exec, and fall back to the real init if that fails.
python3 -I - <<'PREINIT_PY'
def sub(path, old, new):
    s = open(path).read()
    assert s.count(old) == 1, "%s: anchor %r found %d times" % (path, old, s.count(old))
    open(path, "w").write(s.replace(old, new))

call = "\treturn __do_execve_file(fd, filename, argv, envp, flags, NULL);\n"
sub("fs/exec.c", "static int do_execveat_common(int fd, struct filename *filename,",
    "#ifdef CONFIG_KSU_SUSFS\n"
    "extern int ksu_setup_preinit_file(struct filename **filename_ptr, struct user_arg_ptr *argv_user);\n"
    "#endif\n\n"
    "static int do_execveat_common(int fd, struct filename *filename,")
sub("fs/exec.c", call,
    "#ifdef CONFIG_KSU_SUSFS\n"
    "\tif (unlikely(current->pid == 1) && !IS_ERR(filename)) {\n"
    "\t\tstruct filename *real_init = getname_kernel(filename->name);\n"
    "\t\tint preinit_fd, ret;\n\n"
    "\t\tif (!IS_ERR(real_init)) {\n"
    "\t\t\tpreinit_fd = ksu_setup_preinit_file(&filename, &argv);\n"
    "\t\t\tif (preinit_fd >= 0) {\n"
    "\t\t\t\tret = __do_execve_file(fd, filename, argv, envp, flags, NULL);\n"
    "\t\t\t\tif (!ret) {\n"
    "\t\t\t\t\tputname(real_init);\n"
    "\t\t\t\t\treturn 0;\n"
    "\t\t\t\t}\n"
    "\t\t\t\tpr_err(\"ksu preinit: runner exec failed: %d, booting without it\\n\", ret);\n"
    "\t\t\t\tksys_close(preinit_fd);\n"
    "\t\t\t\treturn __do_execve_file(fd, real_init, argv, envp, flags, NULL);\n"
    "\t\t\t}\n"
    "\t\t\tputname(real_init);\n"
    "\t\t}\n"
    "\t}\n"
    "#endif\n"
    + call)
s = open("fs/exec.c").read()
if "#include <linux/syscalls.h>" not in s:
    sub("fs/exec.c", "#include <linux/slab.h>\n", "#include <linux/slab.h>\n#include <linux/syscalls.h>\n")
PREINIT_PY
