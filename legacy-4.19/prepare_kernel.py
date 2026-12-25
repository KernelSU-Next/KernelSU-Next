#!/usr/bin/env python3
"""Kernel-side changes KernelSU-Next dev needs on the 4.19 tree. Run from the kernel root."""
import re
def sub(p, old, new, n=1):
    s=open(p).read(); c=s.count(old)
    assert c==n, (p, old, c)
    open(p,'w').write(s.replace(old,new))

# ---- fs/namespace.c : path_umount backport (needed by KernelSU kernel_umount)
sub('fs/namespace.c','SYSCALL_DEFINE2(umount, char __user *, name, int, flags)\n',
"""static int can_umount(const struct path *path, int flags)
{
	struct mount *mnt = real_mount(path->mnt);

	if (flags & ~(MNT_FORCE | MNT_DETACH | MNT_EXPIRE | UMOUNT_NOFOLLOW))
		return -EINVAL;
	if (!may_mount())
		return -EPERM;
	if (path->dentry != path->mnt->mnt_root)
		return -EINVAL;
	if (!check_mnt(mnt))
		return -EINVAL;
	if (mnt->mnt.mnt_flags & MNT_LOCKED) /* Check optimistically */
		return -EINVAL;
	if (flags & MNT_FORCE && !capable(CAP_SYS_ADMIN))
		return -EPERM;
	return 0;
}

int path_umount(struct path *path, int flags)
{
	struct mount *mnt = real_mount(path->mnt);
	int ret;

	ret = can_umount(path, flags);
	if (!ret)
		ret = do_umount(mnt, flags);

	/* we mustn't call path_put() as that would clear mnt_expiry_mark */
	dput(path->dentry);
	mntput_no_expire(mnt);
	return ret;
}

SYSCALL_DEFINE2(umount, char __user *, name, int, flags)
""")

# ---- kernel/module.c : helper missing in the tree (only visible with CONFIG_MODULES=y)
sub('kernel/module.c','static void module_assert_mutex_or_preempt(void)\n{\n',
    'static void module_assert_mutex(void)\n{\n\tlockdep_assert_held(&module_mutex);\n}\n\nstatic void module_assert_mutex_or_preempt(void)\n{\n')
# ---- scripts/Makefile.extrawarn : unconditional flag that older clang rejects (the cc-disable-warning line above already covers it)
sub('scripts/Makefile.extrawarn','KBUILD_CFLAGS += -Wno-default-const-init-unsafe\n','')

# ---- qcacld: uses the stacktrace API, which only exists with CONFIG_STACKTRACE (surfaces once DEBUG_KERNEL is on)
sub('drivers/staging/qca-wifi-host-cmn/qdf/linux/src/qdf_threads.c','#if defined(CONFIG_DEBUG_KERNEL)\n#define QDF_PRINT_TRACE_COUNT 32\n',
    '#if defined(CONFIG_DEBUG_KERNEL) && defined(CONFIG_STACKTRACE)\n#define QDF_PRINT_TRACE_COUNT 32\n')
# ---- fs/namespace.c : path_mount backport (upstream 5.9 split of do_mount, needed by KernelSU su_mount_ns)
def split_do_mount():
    p='fs/namespace.c'; s=open(p).read()
    head='long do_mount(const char *dev_name, const char __user *dir_name,\n\t\tconst char *type_page, unsigned long flags, void *data_page)\n{\n\tstruct path path;\n'
    assert s.count(head)==1
    a=s.index(head); b=s.index('\n}\n',a)+3
    fn=s[a:b]
    def one(old,new):
        nonlocal fn
        assert fn.count(old)==1,old
        fn=fn.replace(old,new)
    one(head,'int path_mount(const char *dev_name, struct path *path,\n\t\tconst char *type_page, unsigned long flags, void *data_page)\n{\n')
    one('\t/* ... and get the mountpoint */\n\tretval = user_path(dir_name, &path);\n\tif (retval)\n\t\treturn retval;\n\n','')
    one('retval = security_sb_mount(dev_name, &path,','retval = security_sb_mount(dev_name, path,')
    one('\tif (retval)\n\t\tgoto dput_out;\n','\tif (retval)\n\t\treturn retval;\n')
    one('path.mnt->mnt_flags & MNT_ATIME_MASK','path->mnt->mnt_flags & MNT_ATIME_MASK')
    for f in ('do_reconfigure_mnt','do_remount','do_loopback','do_change_type','do_move_mount','do_new_mount'):
        one(f+'(&path, ',f+'(path, ')
    one('dput_out:\n\tpath_put(&path);\n\treturn retval;\n','\treturn retval;\n')
    wrapper='''
long do_mount(const char *dev_name, const char __user *dir_name,
		const char *type_page, unsigned long flags, void *data_page)
{
	struct path path;
	int ret;

	ret = user_path(dir_name, &path);
	if (ret)
		return ret;
	ret = path_mount(dev_name, &path, type_page, flags, data_page);
	path_put(&path);
	return ret;
}
'''
    open(p,'w').write(s[:a]+fn+wrapper+s[b:])
split_do_mount()

# ---- arm64 debug-monitors.c : this tree leaves "debug_enabled" false (and boots with
# "nodebugmon"), so MDSCR.KDE is never set and the single-step that every
# out-of-line kprobe relies on does not fire: the first probe hit ends in
# "undefined instruction". Keep userspace-facing debug off, but allow KDE for EL1.
sub('arch/arm64/kernel/debug-monitors.c','\tif (enable && debug_enabled) {\n',
    '\t/* kprobes single-step at EL1 and need KDE even with "nodebugmon" */\n'
    '\tif (!debug_enabled)\n\t\tenable &= DBG_MDSCR_KDE;\n\n\tif (enable) {\n')

# The fixes below are latent bugs of the tree that only show once tracing is enabled.
# ---- f2fs : the trace header lists CP_XATTR_DIR but the enum does not declare it
sub('fs/f2fs/f2fs.h','\tCP_RECOVER_DIR,\n','\tCP_RECOVER_DIR,\n\tCP_XATTR_DIR,\n')

# ---- msm_vidc : the tracepoints are only instantiated by msm_vidc_debug.o, which is built
# with CONFIG_DEBUG_FS only; msm_vidc_common.c defines CREATE_TRACE_POINTS after the
# header was already included, so nothing emits them without debugfs
p='drivers/media/platform/msm/vidc_3x/msm_vidc_common.c'
sub(p,'\n#ifdef CONFIG_TRACEPOINTS\n#define CREATE_TRACE_POINTS\n#endif\n','')
sub(p,'#include "msm_vidc_common.h"\n',
    '#if defined(CONFIG_TRACEPOINTS) && !defined(CONFIG_DEBUG_FS)\n#define CREATE_TRACE_POINTS\n#endif\n#include "msm_vidc_common.h"\n')
