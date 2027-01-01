#include "ksu.h"
#include "linux/cred.h"
#include "linux/namei.h"
#include "util.h"
#include <linux/err.h>
#include <linux/fs.h>
#include <linux/list.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/types.h>
#include <linux/version.h>
#ifdef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
#include <linux/kthread.h>
#include <linux/sched.h>
#endif
#include <linux/compiler.h>  // WRITE_ONCE
#include <linux/delay.h>     // msleep
#include <linux/preempt.h>   // in_atomic()
#include <linux/irqflags.h>  // irqs_disabled()
#include <linux/atomic.h>    // cmpxchg

#include "policy/allowlist.h"
#include "policy/uid_policy.h"
#include "manager/apk_sign.h"
#include "klog.h" // IWYU pragma: keep
#include "manager/manager_identity.h"
#include "manager/manager_type.h"
#include "manager/throne_tracker.h"

static DEFINE_MUTEX(throne_tracker_mutex);

uid_t ksu_manager_appid = KSU_INVALID_APPID;

void ksu_set_manager_appid(uid_t appid)
{
    bool changed;

    mutex_lock(&ksu_uid_policy_mutex);
    changed = ksu_manager_appid != appid;
    if (changed) {
        WRITE_ONCE(ksu_manager_appid, appid);
        ksu_uid_policy_changed();
    }
    mutex_unlock(&ksu_uid_policy_mutex);

    if (changed)
        ksu_uid_policy_notify();
}

#define DATA_PATH_LEN 384 // 384 is enough for /data/app/<package>/base.apk

static char cached_manager_apk_path[DATA_PATH_LEN];

#define SYSTEM_PACKAGES_LIST_PATH "/data/system/packages.list"

struct uid_data {
	struct list_head list;
	u32 uid;
	char package[KSU_MAX_PACKAGE_NAME];
};

static void crown_manager(const char *apk, struct list_head *uid_data, int type)
{
	struct list_head *list = (struct list_head *)uid_data;
	struct uid_data *np;
	const char *target_pkg;

#ifdef KSU_MANAGER_PACKAGE
	target_pkg = KSU_MANAGER_PACKAGE;
#else
	char pkg[KSU_MAX_PACKAGE_NAME];
	char dir_path[DATA_PATH_LEN];
	char *last_slash;

	strscpy(dir_path, apk, sizeof(dir_path));
	last_slash = strrchr(dir_path, '/');
	if (last_slash)
		*last_slash = '\0'; // strip /base.apk

	if (get_pkg_from_apk_dir_path(pkg, dir_path) < 0) {
		pr_err("Failed to get package name from apk dir path: %s\n", dir_path);
		return;
	}
	pr_info("manager pkg: %s\n", pkg);
	target_pkg = pkg;
#endif

	list_for_each_entry (np, list, list) {
		if (strncmp(np->package, target_pkg, KSU_MAX_PACKAGE_NAME) == 0) {
			pr_info("Crowning manager: %s(uid=%d)\n", target_pkg, np->uid);
			ksu_set_manager_type(type);
			ksu_set_manager_appid(np->uid);
			break;
		}
	}
}

struct data_path {
	char dirpath[DATA_PATH_LEN];
	int depth;
	struct list_head list;
};

struct my_dir_context {
	struct dir_context ctx;
	struct list_head *data_path_list;
	char *parent_dir;
	void *private_data;
	int depth;
};
// https://docs.kernel.org/filesystems/porting.html
// filldir_t (readdir callbacks) calling conventions have changed. Instead of returning 0 or -E... it returns bool now. false means "no more" (as -E... used to) and true - "keep going" (as 0 in old calling conventions). Rationale: callers never looked at specific -E... values anyway. -> iterate_shared() instances require no changes at all, all filldir_t ones in the tree converted.
#if LINUX_VERSION_CODE >= KERNEL_VERSION(6, 1, 0)
#define FILLDIR_RETURN_TYPE bool
#define FILLDIR_ACTOR_CONTINUE true
#define FILLDIR_ACTOR_STOP false
#else
#define FILLDIR_RETURN_TYPE int
#define FILLDIR_ACTOR_CONTINUE 0
#define FILLDIR_ACTOR_STOP -EINVAL
#endif

static bool maybe_manager_apk_dir(const char *path)
{
#ifdef KSU_MANAGER_PACKAGE
	_Static_assert(sizeof(KSU_MANAGER_PACKAGE) < KSU_MAX_PACKAGE_NAME, "KSU_MANAGER_PACKAGE too long!");
	char pkg[KSU_MAX_PACKAGE_NAME];
	if (get_pkg_from_apk_dir_path(pkg, path) < 0) {
		pr_err("Failed to get package name from apk dir path: %s\n", path);
		return false;
	}

	// pkg is `<real package>`
	return strncmp(pkg, KSU_MANAGER_PACKAGE, sizeof(KSU_MANAGER_PACKAGE)) == 0;
#else
	return true;
#endif
}

static FILLDIR_RETURN_TYPE my_actor(struct dir_context *ctx, const char *name, int namelen, loff_t off, u64 ino,
				    unsigned int d_type)
{
	struct my_dir_context *my_ctx =
		container_of(ctx, struct my_dir_context, ctx);

	// we put the apk path we collected here
	char *candidate_path = (char *)my_ctx->private_data;

	char dirpath[DATA_PATH_LEN];

	if (!strncmp(name, "..", namelen) || !strncmp(name, ".", namelen))
		return FILLDIR_ACTOR_CONTINUE; // Skip "." and ".."

	if (d_type == DT_DIR && namelen >= 8 && !strncmp(name, "vmdl", 4) &&
		!strncmp(name + namelen - 4, ".tmp", 4)) {
		pr_info("Skipping directory: %.*s\n", namelen, name);
		return FILLDIR_ACTOR_CONTINUE; // Skip staging package
	}

	if (snprintf(dirpath, DATA_PATH_LEN, "%s/%.*s", my_ctx->parent_dir, namelen,
				name) >= DATA_PATH_LEN) {
		pr_err("Path too long: %s/%.*s\n", my_ctx->parent_dir, namelen, name);
		return FILLDIR_ACTOR_CONTINUE;
	}

	if (d_type == DT_DIR && my_ctx->depth > 0) {
		struct data_path *data = kzalloc(sizeof(struct data_path), GFP_KERNEL);

		if (!data) {
			pr_err("Failed to allocate memory for %s\n", dirpath);
			return FILLDIR_ACTOR_CONTINUE;
		}

		strscpy(data->dirpath, dirpath, DATA_PATH_LEN);
		data->depth = my_ctx->depth - 1;
		list_add_tail(&data->list, my_ctx->data_path_list);

		return FILLDIR_ACTOR_CONTINUE;
	}
	// now put this on candidate_path
	if (d_type == DT_REG && namelen == 8 && !memcmp(name, "base.apk", 8)) {
		if (maybe_manager_apk_dir(my_ctx->parent_dir)) {
			snprintf(candidate_path, DATA_PATH_LEN, "%s/%.*s", my_ctx->parent_dir, namelen, name);
			strcpy(cached_manager_apk_path, candidate_path);
		}
		// As soon as we met the base.apk, we can stop
		return FILLDIR_ACTOR_STOP;
	}

	return FILLDIR_ACTOR_CONTINUE;
}

static int search_manager(const char *path, int depth, struct list_head *uid_data)
{
	int i, stop = 0, found = KSU_MANAGER_UNKNOWN;
	struct list_head data_path_list;
	INIT_LIST_HEAD(&data_path_list);
	unsigned long data_app_magic = 0;

	// First depth
	struct data_path data;
	strscpy(data.dirpath, path, DATA_PATH_LEN);
	data.depth = depth;
	list_add_tail(&data.list, &data_path_list);

	// we put the apk path we collected here
	char candidate_path[DATA_PATH_LEN];
	candidate_path[0] = 0;

	for (i = depth; i >= 0; i--) {
		struct data_path *pos, *n;

		list_for_each_entry_safe (pos, n, &data_path_list, list) {
			if (stop)
				goto skip_iterate;
			struct my_dir_context ctx = { .ctx.actor = my_actor,
										.data_path_list = &data_path_list,
										.parent_dir = pos->dirpath,
										.private_data = candidate_path,
										.depth = pos->depth };
			struct file *file = ksu_filp_open_nonotify(pos->dirpath, O_RDONLY | O_NOFOLLOW | O_NOATIME | O_DIRECTORY);
			if (IS_ERR(file)) {
				pr_err("Failed to open directory: %s, err: %ld\n", pos->dirpath, PTR_ERR(file));
				goto skip_iterate;
			}

			// grab magic on first folder, which is /data/app
			if (!data_app_magic) {
				if (file->f_inode->i_sb->s_magic) {
					data_app_magic = file->f_inode->i_sb->s_magic;
					pr_info("%s: dir: %s got magic! 0x%lx\n", __func__, pos->dirpath, data_app_magic);
				} else {
					filp_close(file, NULL);
					goto skip_iterate;
				}
			}

			if (file->f_inode->i_sb->s_magic != data_app_magic) {
				pr_info("%s: skip: %s magic: 0x%lx expected: 0x%lx\n", __func__, pos->dirpath,
					file->f_inode->i_sb->s_magic, data_app_magic);
				filp_close(file, NULL);
				goto skip_iterate;
			}

			candidate_path[0] = 0; // Reset for this iteration
			iterate_dir(file, &ctx.ctx);
			filp_close(file, NULL);

			if (!candidate_path[0])
				goto skip_iterate;

			int type = ksu_match_manager_apk(candidate_path);

			// Only crown if verification passes
			if (likely(type == KSU_MANAGER_UNKNOWN))
				goto skip_iterate;

			// Verified manager found, halt outer loop
			stop = 1;
			found = type;
			crown_manager(candidate_path, uid_data, type);

		skip_iterate:
			list_del(&pos->list);
			if (pos != &data)
				kfree(pos);
		}
	}

	return found;
}

static bool is_uid_exist(uid_t uid, char *package, void *data)
{
	struct list_head *list = (struct list_head *)data;
	struct uid_data *np;

	bool exist = false;
	list_for_each_entry (np, list, list) {
		if (np->uid == uid % PER_USER_RANGE &&
			strncmp(np->package, package, KSU_MAX_PACKAGE_NAME) == 0) {
			exist = true;
			break;
		}
	}
	return exist;
}

void ksu_identify_manager(void)
{
	LIST_HEAD(no_packages);
	const struct cred *old_cred;

	mutex_lock(&throne_tracker_mutex);
	old_cred = override_creds(ksu_cred);
	// Nothing to crown with an empty list, this only records the type. The
	// appid is set later from packages.list as usual.
	ksu_set_manager_type(search_manager("/data/app", 2, &no_packages));
	cached_manager_apk_path[0] = 0;
	revert_creds(old_cred);
	mutex_unlock(&throne_tracker_mutex);
}

static void track_throne_function(bool prune_only)
{
	mutex_lock(&throne_tracker_mutex);
	const struct cred *old_cred = override_creds(ksu_cred);
	struct file *fp = NULL;
	int t;
	long err = -ENOENT;

	// Retry (open; avoids races with pkg. mgr. packages.list update(s); hint: is_lock_held)
	for (t = 0;
		t < 10 && IS_ERR(fp = filp_open(SYSTEM_PACKAGES_LIST_PATH, O_RDONLY, 0));
		t++) {
			err = PTR_ERR(fp);
			if (!is_lock_held(SYSTEM_PACKAGES_LIST_PATH) &&
				err != -EBUSY && err != -EAGAIN && err != -ENOENT)
					break;
			msleep(100);
	}
	if (IS_ERR(fp)) {
		pr_err("%s: open " SYSTEM_PACKAGES_LIST_PATH " failed: %ld\n",
			__func__, err);
		goto out_revert_cred;
	}

	struct list_head uid_list;
	INIT_LIST_HEAD(&uid_list);

	char chr = 0;
	loff_t pos = 0;
	loff_t line_start = 0;
	char buf[KSU_MAX_PACKAGE_NAME];
	for (;;) {
		ssize_t count = kernel_read(fp, &chr, sizeof(chr), &pos);
		if (count != sizeof(chr))
			break;
		if (chr != '\n')
			continue;

		count = kernel_read(fp, buf, sizeof(buf) - 1, &line_start);
		if (count <= 0) {
			break;
		}
		buf[count] = '\0';

		struct uid_data *data = kzalloc(sizeof(*data), GFP_KERNEL);
		if (!data) {
			filp_close(fp, 0);
			goto out;
		}

		char *tmp = buf;
		const char *delim = " ";
		char *package = strsep(&tmp, delim);
		char *uid = strsep(&tmp, delim);
		if (!uid || !package) {
			kfree(data);
			pr_err("update_uid: package or uid is NULL!\n");
			break;
		}

		u32 res;
		if (kstrtou32(uid, 10, &res)) {
			kfree(data);
			pr_err("update_uid: uid parse err\n");
			break;
		}
		data->uid = res;
		strscpy(data->package, package, sizeof(data->package));
		list_add_tail(&data->list, &uid_list);
		// reset line start
		line_start = pos;
	}
	filp_close(fp, 0);

	// now update uid list
	struct uid_data *np;
	struct uid_data *n;

	if (prune_only)
		goto prune;

	// first, check if manager_uid exist!
	uid_t manager_package_uid = KSU_INVALID_APPID;
	bool need_rescan = false;
	list_for_each_entry (np, &uid_list, list) {
#ifdef KSU_MANAGER_PACKAGE
		if (strcmp(np->package, KSU_MANAGER_PACKAGE) == 0) {
			manager_package_uid = np->uid;
			break;
		}
#else
		if (np->uid == ksu_get_manager_appid()) {
			manager_package_uid = np->uid;
			break;
		}
#endif
	}

	if (manager_package_uid == KSU_INVALID_APPID) {
		cached_manager_apk_path[0] = 0;
		if (ksu_is_manager_appid_valid()) {
			pr_info("manager is uninstalled, invalidate it!\n");
			ksu_invalidate_manager_uid();
			ksu_set_manager_type(KSU_MANAGER_UNKNOWN);
			// Do not return here: replacing a manager uninstalls the old
			// package and installs the new one, and a single packages.list
			// update can carry both. Returning would leave the replacement
			// uncrowned until some later package event or a reboot, and the
			// rescan below is exactly where an unpinned kernel finds it.
		}
#ifndef KSU_MANAGER_PACKAGE
		// Unpinned: package name unknown; rescan to find it
		need_rescan = true;
#endif
	} else {
		if (!ksu_is_manager_appid_valid()) {
			need_rescan = true;
		} else if (unlikely(np->uid != ksu_get_manager_appid())) {
			// this should not happen in normal android system
			pr_info("manager uid changed, invalidate it!\n");
			cached_manager_apk_path[0] = 0;
			ksu_invalidate_manager_uid();
			ksu_set_manager_type(KSU_MANAGER_UNKNOWN);
			need_rescan = true;
		} else {
			// uid unchanged, skip
			pr_info("manager uid unchanged, skip search!\n");
		}
	}

	if (need_rescan) {
		// If the apk path still exists, the verification result won't be changed
		if (cached_manager_apk_path[0]) {
			struct path p;
			int ret = kern_path(cached_manager_apk_path, 0, &p);
			if (ret == 0) {
				// skip search
				pr_info("manager apk path unchanged, skip search!\n");
				path_put(&p);
				goto prune;
			} else if (ret != -ENOENT) {
				pr_err("stat cached manager path failed: %d (path=%s)\n", ret, cached_manager_apk_path);
			}
		}
#ifdef KSU_MANAGER_PACKAGE
		pr_info("Searching manager " KSU_MANAGER_PACKAGE "...\n");
#else
		pr_info("Searching manager...\n");
#endif
		search_manager("/data/app", 2, &uid_list);
		pr_info("Search manager finished\n");
	}

prune:
	// then prune the allowlist
	ksu_prune_allowlist(is_uid_exist, &uid_list);
out:
	// free uid_list
	list_for_each_entry_safe (np, n, &uid_list, list) {
		list_del(&np->list);
		kfree(np);
	}
out_revert_cred:
	revert_creds(old_cred);
	mutex_unlock(&throne_tracker_mutex);
}

#ifdef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
static struct task_struct *throne_thread;
static int throne_tracker_thread(void *data);

// Wrapper
void track_throne(bool prune_only)
{
	struct task_struct *t;

	/*
	 * Single-flight; do nothing if thread running
	 *                race closure via sentinel set: ERR_PTR(-EINPROGRESS)
	 *
	 */
	if (cmpxchg(&throne_thread, NULL,
			(struct task_struct *)ERR_PTR(-EINPROGRESS)) != NULL)
		return;

	t = kthread_run(throne_tracker_thread,
			(void *)(unsigned long)prune_only,
			"throne_tracker");

	if (IS_ERR(t))
		WRITE_ONCE(throne_thread, NULL);
	else
		WRITE_ONCE(throne_thread, t);
}

// Threaded
static int throne_tracker_thread(void *data)
{
	bool prune_only = (bool)(unsigned long)data;

	pr_info("%s: pid: %d started (prune_only=%d)\n",
		__func__, current->pid, prune_only);

	track_throne_function(prune_only);

	// clear slot before renewing uid filters so concurrent updates re-trigger
	WRITE_ONCE(throne_thread, NULL);

	if (!prune_only)
		susfs_renew_uid_filters();

	pr_info("%s: pid: %d exit\n", __func__, current->pid);
	return 0;
}
#else
void track_throne(bool prune_only)
{
	track_throne_function(prune_only);
}
#endif // CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED

void __init ksu_throne_tracker_init()
{
	// nothing to do
}

void __exit ksu_throne_tracker_exit()
{
	// nothing to do
}
