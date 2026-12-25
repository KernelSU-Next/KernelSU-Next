// SPDX-License-Identifier: GPL-2.0
#include <linux/module.h>
#include <linux/fs.h>
#include <linux/namei.h>
#include <linux/fsnotify_backend.h>
#include <linux/sched.h>
#include <linux/slab.h>
#include <linux/rculist.h>
#include <linux/task_work.h>
#include <linux/version.h>
#include "klog.h" // IWYU pragma: keep
#include "manager/throne_tracker.h"

#define MASK_SYSTEM (FS_CREATE | FS_MOVE | FS_EVENT_ON_CHILD)

struct watch_dir {
	const char *path;
	u32 mask;
	struct path kpath;
	struct inode *inode;
	struct fsnotify_mark *mark;
};

static struct fsnotify_group *ksu_fsnotify_group;

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
/* not declared in the public header on these kernels */
extern void fsnotify_wait_marks_destroyed(void);
#endif

#ifndef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
static void ksu_track_throne_tw_func(struct callback_head *cb)
{
    kfree(cb);
    // Runs after exit_fs() if the task is exiting; path lookups would oops
    if (current->flags & PF_EXITING)
        return;
    track_throne(false);
    susfs_renew_uid_filters();
}

// Never scan from the fsnotify handler: fsnotify_mark_srcu and the rename's dir
// locks would be held for the whole scan. Defer with task_work, not a kthread
// or kworker: the scan must finish before the rename returns, or the manager
// can be opened before it is crowned, and it must run in the renamer's
// (Android's) namespaces, which differ from init_task's on WSA/Waydroid.
static void ksu_defer_track_throne(void)
{
    struct callback_head *cb;

    if (!(current->flags & PF_KTHREAD)) {
        cb = kzalloc(sizeof(*cb), GFP_KERNEL);
        if (cb) {
            cb->func = ksu_track_throne_tw_func;
            if (!task_work_add(current, cb, TWA_RESUME))
                return;
            kfree(cb);
        }
    }
    pr_warn("defer track_throne failed, run it inline\n");
    track_throne(false);
    susfs_renew_uid_filters();
}
#endif


#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
static int ksu_handle_event(struct fsnotify_group *group, struct inode *inode,
                            u32 mask, const void *data, int data_type,
                            const unsigned char *file_name, u32 cookie,
                            struct fsnotify_iter_info *iter_info)
{
    if (!file_name)
        return 0;
    if (mask & FS_ISDIR)
        return 0;
    if (!strcmp((const char *)file_name, "packages.list")) {
        pr_info("packages.list detected: %d\n", mask);
#ifdef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
        track_throne(false);
#else
        ksu_defer_track_throne();
#endif
    }
    return 0;
}
#else
static int ksu_handle_inode_event(struct fsnotify_mark *mark, u32 mask,
                                  struct inode *inode, struct inode *dir,
                                  const struct qstr *file_name, u32 cookie)
{
    if (!file_name)
        return 0;
    if (mask & FS_ISDIR)
        return 0;
    if (file_name->len == 13 && !memcmp(file_name->name, "packages.list", 13)) {
        pr_info("packages.list detected: %d\n", mask);
#ifdef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
        track_throne(false);
#else
        ksu_defer_track_throne();
#endif
    }
    return 0;
}
#endif

/*
 * The kernel calls group->ops->free_mark() unconditionally from
 * fsnotify_final_mark_destroy() (no NULL check), and the marks here come from
 * kzalloc() - not from fsnotify_mark_cache - so this is what releases them.
 */
static void ksu_free_mark(struct fsnotify_mark *mark)
{
	kfree(mark);
}

static const struct fsnotify_ops ksu_ops = {
#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
	.handle_event = ksu_handle_event,
#else
	.handle_inode_event = ksu_handle_inode_event,
#endif
	.free_mark = ksu_free_mark,
};

static int add_mark_on_inode(struct inode *inode, u32 mask,
                             struct fsnotify_mark **out)
{
	struct fsnotify_mark *m;

	m = kzalloc(sizeof(*m), GFP_KERNEL);
	if (!m)
		return -ENOMEM;

	fsnotify_init_mark(m, ksu_fsnotify_group);
	m->mask = mask;

	if (fsnotify_add_inode_mark(m, inode, 0)) {
		fsnotify_put_mark(m);
		return -EINVAL;
	}
	*out = m;
	return 0;
}

static int watch_one_dir(struct watch_dir *wd)
{
	int ret = kern_path(wd->path, LOOKUP_FOLLOW, &wd->kpath);
	if (ret) {
		pr_info("path not ready: %s (%d)\n", wd->path, ret);
		return ret;
	}
	wd->inode = d_inode(wd->kpath.dentry);
	ihold(wd->inode);

	ret = add_mark_on_inode(wd->inode, wd->mask, &wd->mark);
	if (ret) {
		pr_err("Add mark failed for %s (%d)\n", wd->path, ret);
		path_put(&wd->kpath);
		iput(wd->inode);
		wd->inode = NULL;
		return ret;
	}
	pr_info("watching %s\n", wd->path);
	return 0;
}

static void unwatch_one_dir(struct watch_dir *wd)
{
	if (wd->mark) {
		fsnotify_destroy_mark(wd->mark, ksu_fsnotify_group);
		fsnotify_put_mark(wd->mark);
		wd->mark = NULL;
	}
	if (wd->inode) {
		iput(wd->inode);
		wd->inode = NULL;
	}
	if (wd->kpath.dentry) {
		path_put(&wd->kpath);
		memset(&wd->kpath, 0, sizeof(wd->kpath));
	}
}

static struct watch_dir ksu_watch_dir_data_system = { .path = "/data/system",
                                                    .mask = MASK_SYSTEM };

int ksu_observer_init(void)
{
	int ret = 0;

#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 0, 0)
	ksu_fsnotify_group = fsnotify_alloc_group(&ksu_ops, 0);
#else
	ksu_fsnotify_group = fsnotify_alloc_group(&ksu_ops);
#endif
	if (IS_ERR(ksu_fsnotify_group))
		return PTR_ERR(ksu_fsnotify_group);

	ret = watch_one_dir(&ksu_watch_dir_data_system);
	pr_info("observer init done\n");
	return 0;
}

void __exit ksu_observer_exit(void)
{
	unwatch_one_dir(&ksu_watch_dir_data_system);
	/*
	 * A group's marks are released by a delayed work
	 * (fsnotify_mark_destroy_workfn) that runs after synchronize_srcu() and calls
	 * group->ops->free_mark(), reading mark->group on the way.  Drain that work
	 * *before* dropping the group: dropping it first makes those callbacks read a
	 * freed group, and returning before the work has run at all lets the module be
	 * unloaded while the callback text is still pending - either way, a
	 * use-after-free in fsnotify_mark_destroy_workfn.
	 */
	fsnotify_wait_marks_destroyed();
	// Wait for mark callbacks before module code is freed.
	fsnotify_destroy_group(ksu_fsnotify_group);
	pr_info("observer exit done\n");
}
