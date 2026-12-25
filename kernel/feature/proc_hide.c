#include <linux/kernel.h>
#include <linux/uidgid.h>
#include <linux/cred.h>
#include <linux/string.h>
#include <linux/types.h>

#include "klog.h" // IWYU pragma: keep
#include "policy/allowlist.h"
#include "feature/proc_hide.h"

/*
 * KernelSU symbols that do not contain "ksu"/"kernelsu" as a substring.
 * Only names that would look suspicious to a root-detection scan are
 * listed; generic sepolicy-engine helper names are intentionally left
 * visible because they carry no KSU signal.
 */
static const char * const ksu_hidden_names[] = {
	/* init / escape helpers (selinux/selinux.c) */
	"escape_to_root_for_init",
	"escape_to_root_for_adb_root",
	"escape_with_root_profile",
	"transitive_to_domain",
	"cache_sid",
	"is_task_ksu_domain",
	"is_ksu_domain",
	"is_zygote",
	"is_init",
	"is_sid_match",
	"cached_su_sid",
	"cached_zygote_sid",
	"cached_init_sid",
	"su_sid",
	"priv_app_sid",

	/* throne / manager tracking */
	"track_throne",
	"crown_manager",
	"manager_or_root",
	"only_manager",
	"only_root",
	"allowed_for_su",
	"is_manager_apk",
	"search_manager",
	"get_pkg_from_apk_path",
	"is_exec_adbd",
	"is_libadbroot_ok",
	"is_uid_exist",

	/* profiles / allowlist data and helpers */
	"allow_list",
	"allow_list_count",
	"allowlist_mutex",
	"default_root_profile",
	"default_non_root_profile",
	"allow_shell",
	"profile_valid",
	"migrate_profile",
	"put_perm_data",
	"release_perm_data",

	/* boot events */
	"on_post_fs_data",
	"on_post_fs_data_cbfun",
	"on_module_mounted",
	"on_boot_completed",
	"nuke_ext4_sysfs",

	/* selinux_hide fops hooks and state */
	"my_sel_open_handle_status",
	"my_selinux_transaction_write",
	"orig_sel_open_handle_status",
	"orig_selinux_transaction_write",
	"hook_selinux_status_open",
	"hook_selinux_transaction_write",
	"unhook_selinux_status_open",
	"unhook_selinux_transaction_write",
	"initialize_fake_status",
	"fake_status",
	"ksu_selinux_hide_is_enabled",

	/* avc spoof (extras.c) */
	"avc_spoof_feature_get",
	"avc_spoof_feature_set",
	"avc_spoof_handler",
	"disable_spoof",
	"boot_completed",
	"get_sid",

	/* sucompat helpers */
	"su_compat_feature_get",
	"su_compat_feature_set",
	"su_compat_handler",
	"userspace_stack_buffer",
	"sh_user_path",
	"ksud_user_path",

	/* feature handlers */
	"kernel_adb_root_feature_get",
	"kernel_adb_root_feature_set",
	"kernel_umount_feature_get",
	"kernel_umount_feature_set",
	"sulog_feature_get",
	"sulog_feature_set",
	"selinux_hide_status_feature_get",
	"selinux_hide_status_feature_set",
	"selinux_hide_status_handler",

	/* adb_root data */
	"kLibAdbRoot",
	"kLdPreload",
	"kLdLibraryPath",

	/* init.rc read proxy (ksud_integration.c, manual-hook path) */
	"is_init_rc",
	"load_module_rc_once",
	"free_module_rc",
	"read_proxy",
	"read_iter_proxy",
	"fops_proxy",
	"orig_read",
	"orig_read_iter",
	"module_rc_buf",
	"module_rc_len",

	/* supercall dispatch handlers */
	"do_grant_root",
	"do_get_info",
	"do_get_info_legacy",
	"do_report_event",
	"do_set_sepolicy",
	"do_check_safemode",
	"do_new_get_allow_list_common",
	"do_new_get_deny_list",
	"do_new_get_allow_list",
	"do_get_allow_list_common",
	"do_get_deny_list",
	"do_get_allow_list",
	"do_uid_granted_root",
	"do_uid_should_umount",
	"do_get_manager_appid",
	"do_get_app_profile",
	"do_set_app_profile",
	"do_get_feature",
	"do_set_feature",
	"do_get_wrapper_fd",
	"do_manage_mark",
	"do_get_hook_mode",
	"do_get_version_tag",
	"do_nuke_ext4_sysfs",
	"add_try_umount",
	"do_set_init_pgrp",
	"do_get_sulog_fd",
	"do_disable_escape_to_root",
	"do_persistent_allow_list",
	"handle_sepolicy",
	"handle_sepolicy_fn",
	"apply_one_sepolicy_cmd",

	/* symbol resolver */
	"find_kernel_symbol_exact",
	"find_kernel_symbol_exact_cb",
	"resolve_symbol_variant",
	"lookup_symbol_variant_cb",
	"kallsyms_on_each_symbol_fn",
	"kallsyms_on_each_match_symbol_fn",

	/* misc helpers */
	"handle_process_mark",
	"umount_tw_func",
	"watch_one_dir",
	"unwatch_one_dir",
	"calc_hash",
	"check_argv",
	"check_block",
	"check_init_path",
	"read_exact",
	"read_length_prefixed_end",
	"set_expected_size",
	"always_allow",
	"setup_ld_preload",
	"setup_selinux",
	"setup_mount_ns",
	"is_volumedown_enough",
	"volumedown_pressed_count",
	"ksu_compat_sulog",
};

static bool ksu_name_in_hidden_list(const char *name)
{
	int i;

	for (i = 0; i < ARRAY_SIZE(ksu_hidden_names); i++) {
		if (!strcmp(name, ksu_hidden_names[i]))
			return true;
	}
	return false;
}

bool ksu_kallsyms_hide(const char *name)
{
	uid_t uid;

	if (!name || !name[0])
		return false;

	/*
	 * Privileged readers keep full visibility:
	 *  - uid 0 covers ksud, su sessions and root shells
	 *  - allowlisted apps (incl. the manager) keep seeing everything
	 */
	uid = current_uid().val;
	if (uid == 0 || ksu_is_allow_uid(uid))
		return false;

	if (strstr(name, "ksu") || strstr(name, "kernelsu"))
		return true;

	return ksu_name_in_hidden_list(name);
}
