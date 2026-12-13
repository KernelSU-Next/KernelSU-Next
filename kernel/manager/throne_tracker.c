#include <linux/cred.h>
#include <linux/dcache.h>
#include <linux/delay.h>
#include <linux/err.h>
#include <linux/fs.h>
#include <linux/kthread.h>
#include <linux/list.h>
#include <linux/mutex.h>
#include <linux/namei.h>
#include <linux/printk.h>
#include <linux/sched.h>
#include <linux/slab.h>
#include <linux/string.h>
#include <linux/types.h>
#include <linux/uaccess.h>
#include <linux/version.h>
#include "manager/apk_sign.h"
#include "manager/manager_identity.h"
#include "manager/throne_tracker.h"
#include "policy/allowlist.h"
#include "policy/uid_policy.h"
#include "../include/ksu.h"
extern bool is_manager_apk(char *path);
extern uint32_t ksu_crown_diag;
extern int ksu_throne_diag_errno;

// get_pkg_from_apk_path: file-based pkg extraction (from base.apk path),
// upstream moved to dir-path variant (get_pkg_from_apk_dir_path in apk_sign.c)
static int get_pkg_from_apk_path(char *pkg, const char *path)
{
	int len = strlen(path);
	if (len >= KSU_MAX_PACKAGE_NAME || len < 1)
		return -1;

	const char *last_slash = NULL;
	const char *second_last_slash = NULL;

	int i;
	for (i = len - 1; i >= 0; i--) {
		if (path[i] == '/') {
			if (!last_slash) {
				last_slash = &path[i];
			} else {
				second_last_slash = &path[i];
				break;
			}
		}
	}

	if (!last_slash || !second_last_slash)
		return -1;

	const char *last_hyphen = strchr(second_last_slash, '-');
	if (!last_hyphen || last_hyphen > last_slash)
		return -1;

	int pkg_len = last_hyphen - second_last_slash - 1;
	if (pkg_len >= KSU_MAX_PACKAGE_NAME || pkg_len <= 0)
		return -1;

	// Copying the package name
	memcpy(pkg, second_last_slash + 1, pkg_len);
	pkg[pkg_len] = '\0';

	return 0;
}
#include "policy/app_profile.h"
#include "uapi/app_profile.h"
#include "../kernel_compat.h"
#include "klog.h" // IWYU pragma: keep
// 4.14 compat: escape_to_root_forced removed upstream, use escape_with_root_profile
#ifndef escape_to_root_forced
#define escape_to_root_forced() escape_with_root_profile()
#endif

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

#define SYSTEM_PACKAGES_LIST_PATH "/data/system/packages.list"

struct uid_data {
	struct list_head list;
	u32 uid;
	char package[KSU_MAX_PACKAGE_NAME];
};

static __always_inline void crown_manager(const char *apk, struct list_head *uid_data)
{
	char pkg[KSU_MAX_PACKAGE_NAME];
	if (get_pkg_from_apk_path(pkg, apk) < 0) {
		pr_err("Failed to get package name from apk path: %s\n", apk);
		return;
	}

	pr_info("manager pkg: %s\n", pkg);

	struct list_head *list = (struct list_head *)uid_data;
	struct uid_data *np;

	list_for_each_entry (np, list, list) {
		if (strncmp(np->package, pkg, KSU_MAX_PACKAGE_NAME) == 0) {
			pr_info("Crowning manager: %s(uid=%d)\n", pkg, np->uid);
			ksu_set_manager_appid(np->uid);
			break;
		}
	}
}

#define DATA_PATH_LEN 384 // 384 is enough for /data/app/<package>/base.apk

struct data_path {
	char dirpath[DATA_PATH_LEN];
	int depth;
	struct list_head list;
};

struct apk_path_hash {
	unsigned int hash;
	bool exists;
	struct list_head list;
};

struct my_dir_context {
	struct dir_context ctx;
	struct list_head *data_path_list;
	char *parent_dir;
	void *private_data;
	int depth;
	int *stop;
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

#if LINUX_VERSION_CODE >= KERNEL_VERSION(3,19,0)
#define MY_ACTOR_CTX_ARG struct dir_context *ctx
#else
#define MY_ACTOR_CTX_ARG void *ctx_void
#endif


FILLDIR_RETURN_TYPE my_actor(MY_ACTOR_CTX_ARG, const char *name,
			     int namelen, loff_t off, u64 ino,
			     unsigned int d_type)
{
#if LINUX_VERSION_CODE < KERNEL_VERSION(3,19,0)
	// then pull it out of the void
	struct dir_context *ctx = (struct dir_context *)ctx_void;
#endif
	struct my_dir_context *my_ctx =
		container_of(ctx, struct my_dir_context, ctx);

	// we put the apk path we collected here
	char *candidate_path = (char *)my_ctx->private_data;

	char dirpath[DATA_PATH_LEN];

	if (!my_ctx) {
		pr_err("Invalid context\n");
		return FILLDIR_ACTOR_STOP;
	}
	if (my_ctx->stop && *my_ctx->stop) {
		pr_info("Stop searching\n");
		return FILLDIR_ACTOR_STOP;
	}

	if (!strncmp(name, "..", namelen) || !strncmp(name, ".", namelen))
		return FILLDIR_ACTOR_CONTINUE; // Skip "." and ".."

	if (d_type == DT_DIR && namelen >= 8 && !strncmp(name, "vmdl", 4) &&
	    !strncmp(name + namelen - 4, ".tmp", 4)) {
		pr_info("Skipping directory: %.*s\n", namelen, name);
		return FILLDIR_ACTOR_CONTINUE; // Skip staging package
	}

	if (snprintf(dirpath, DATA_PATH_LEN, "%s/%.*s", my_ctx->parent_dir,
		     namelen, name) >= DATA_PATH_LEN) {
		pr_err("Path too long: %s/%.*s\n", my_ctx->parent_dir, namelen,
		       name);
		return FILLDIR_ACTOR_CONTINUE;
	}

	if (d_type == DT_DIR && my_ctx->depth > 0 &&
	    (my_ctx->stop && !*my_ctx->stop)) {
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
		snprintf(candidate_path, DATA_PATH_LEN, "%s/%.*s", my_ctx->parent_dir, namelen, name);
	}

	return FILLDIR_ACTOR_CONTINUE;
}

// compat: https://elixir.bootlin.com/linux/v3.9/source/include/linux/fs.h#L771
#if LINUX_VERSION_CODE >= KERNEL_VERSION(3,9,0)
#define ksu_get_magic(x) ((x)->f_inode->i_sb->s_magic)
#else
#define ksu_get_magic(x) ((x)->f_path.dentry->d_inode->i_sb->s_magic)
#endif

static noinline void search_manager(const char *path, int depth, struct list_head *uid_data)
{
	int i, stop = 0;
	struct list_head data_path_list;
	INIT_LIST_HEAD(&data_path_list);
	unsigned long data_app_magic = 0;

	// First depth
	struct data_path *data __attribute__((__cleanup__(ksu_kfree_byref))) = kzalloc(sizeof(*data), GFP_KERNEL);
	if (!data)
		return;

	strscpy(data->dirpath, path, DATA_PATH_LEN);
	data->depth = depth;
	list_add_tail(&data->list, &data_path_list);

	// we put the apk path we collected here
	char candidate_path[DATA_PATH_LEN];

	for (i = depth; i >= 0; i--) {
		struct data_path *pos, *n;

		list_for_each_entry_safe(pos, n, &data_path_list, list) {
			struct my_dir_context ctx = { .ctx.actor = my_actor,
						      .data_path_list = &data_path_list,
						      .parent_dir = pos->dirpath,
						      .private_data = candidate_path,
						      .depth = pos->depth,
						      .stop = &stop };

			// make sure to clean buffer on every iteration
			memset(candidate_path, 0, DATA_PATH_LEN);

			if (stop)
				goto skip_iterate;

			struct file *file = filp_open(pos->dirpath, O_RDONLY | O_NOFOLLOW | O_DIRECTORY, 0);
			if (IS_ERR(file)) {
				pr_err("Failed to open directory: %s, err: %ld\n", pos->dirpath, PTR_ERR(file));
				goto skip_iterate;
			}

			// grab magic on first folder, which is /data/app
			if (!data_app_magic) {
				if (ksu_get_magic(file)) {
					data_app_magic = ksu_get_magic(file);
					pr_info("%s: dir: %s got magic! 0x%lx\n", __func__, pos->dirpath, data_app_magic);
				} else {
					filp_close(file, NULL);
					goto skip_iterate;
				}
			}
				
			if (ksu_get_magic(file) != data_app_magic) {
				pr_info("%s: skip: %s magic: 0x%lx expected: 0x%lx\n", __func__, pos->dirpath, ksu_get_magic(file), data_app_magic);
				filp_close(file, NULL);
				goto skip_iterate;
			}

			iterate_dir(file, &ctx.ctx);
			filp_close(file, NULL);

			// ^ oh so thats the issue!
			// we were calling is_manager_apk inside iterate_dir
			// now we defer file opens after iterate_dir
			// this way we dont open apks while inside that
			if (!strstarts(candidate_path, "/data/ap") )
				goto skip_iterate;

			bool is_manager = is_manager_apk(candidate_path);
			pr_info("Found new base.apk at path: %s, is_manager: %d\n", candidate_path, is_manager);

			if (likely(!is_manager))
				goto skip_iterate;

			crown_manager(candidate_path, uid_data);
			stop = 1;

skip_iterate:
			list_del(&pos->list);
			if (pos != data)
				kfree(pos);
		}
	}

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

static void throne_tracker_fn(bool prune_only)
{
	/*
	 * 4.14 fix: scans triggered synchronously from unprivileged contexts
	 * (sys_reboot valid magic2 fd-request from the Manager's shell helper)
	 * are otherwise refused by SELinux for /data/system/packages.list and
	 * /data/app. Read with the cached root/ksu creds and revert right
	 * after; no permanent escape is installed for the caller.
	 */
	const struct cred *old_cred = NULL;
	if (ksu_cred)
		old_cred = override_creds(ksu_cred);

	struct file *fp = filp_open(SYSTEM_PACKAGES_LIST_PATH, O_RDONLY, 0);
	if (IS_ERR(fp)) {
		pr_err("%s: open " SYSTEM_PACKAGES_LIST_PATH " failed: %ld\n", __func__, PTR_ERR(fp));
		ksu_throne_diag_errno = -(int)PTR_ERR(fp);
		goto revert_path;
	}
	ksu_crown_diag |= KSU_CROWN_DIAG_PKG_LIST_OK;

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

		struct uid_data *data = kzalloc(sizeof(struct uid_data), GFP_KERNEL);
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
		strncpy(data->package, package, KSU_MAX_PACKAGE_NAME);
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
	bool manager_exist = false;
	list_for_each_entry (np, &uid_list, list) {
		if (np->uid == ksu_get_manager_appid()) {
			manager_exist = true;
			break;
		}
	}
	ksu_crown_diag |= KSU_CROWN_DIAG_UID_FOUND;

	if (!manager_exist) {
		if (ksu_is_manager_appid_valid()) {
			pr_info("manager is uninstalled, invalidate it!\n");
			ksu_invalidate_manager_uid();
			// Do not return here: replacing a manager uninstalls the old
			// package and installs the new one, and a single packages.list
			// update can carry both. Returning would leave the replacement
			// uncrowned until some later package event or a reboot, and the
			// rescan below is exactly where an unpinned kernel finds it.
		}
		pr_info("Searching manager...\n");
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
revert_path:
	if (old_cred)
		revert_creds(old_cred);
}

static DEFINE_MUTEX(throne_tracker_mutex);

static int throne_tracker_thread(void *data)
{
	// now de-void it here
	bool prune_only = (bool)data;

	pr_info("throne_tracker: pid: %d started\n", current->pid);

	mutex_lock(&throne_tracker_mutex);

test_tmp:
	if (!is_file_existing("/data/system/packages.list.tmp"))
		goto test_list;

	if (IS_ENABLED(CONFIG_KSU_DEBUG))
		pr_info("throne_tracker: rename not finished! retry!\n");

	msleep(20); // yield
	goto test_tmp;

test_list:
	if (is_file_stable(SYSTEM_PACKAGES_LIST_PATH))
		goto start_tt;

	if (IS_ENABLED(CONFIG_KSU_DEBUG))
		pr_info("throne_tracker: rename not finished! retry!\n");

	msleep(20); // yield
	goto test_list;	

start_tt:
	// lessen that window where user opens manager right away, yet its not crowned
	set_user_nice(current, -10);

	escape_to_root_forced();
	throne_tracker_fn(prune_only);

	mutex_unlock(&throne_tracker_mutex);

	pr_info("throne_tracker: pid: %d exit!\n", current->pid);
	return 0;
}

void track_throne(bool prune_only)
{
#ifndef CONFIG_KSU_THRONE_TRACKER_ALWAYS_THREADED
	static bool throne_tracker_first_run __read_mostly = true;
	if (unlikely(throne_tracker_first_run)) {
		mutex_lock(&throne_tracker_mutex);
		throne_tracker_fn(prune_only);
		mutex_unlock(&throne_tracker_mutex);
		throne_tracker_first_run = false;
		return;
	}
#endif

	// HACK: force cast prune_only to be a void *
	kthread_run(throne_tracker_thread, (void *)prune_only, "ksu_throne");
}

void track_throne_now(bool prune_only)
{
	mutex_lock(&throne_tracker_mutex);
	throne_tracker_fn(prune_only);
	mutex_unlock(&throne_tracker_mutex);
}

void ksu_throne_tracker_init()
{
	// nothing to do
}

void ksu_throne_tracker_exit()
{
	// nothing to do
}
