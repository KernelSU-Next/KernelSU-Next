#ifndef __KSU_H_APK_V2_SIGN
#define __KSU_H_APK_V2_SIGN

#include <linux/types.h>

#include "manager/manager_type.h"

// Returns the enum ksu_manager_type that signed the APK, or KSU_MANAGER_UNKNOWN.
int ksu_match_manager_apk(char *path);

extern const struct ksu_manager_profile ksu_manager_profiles[];
int get_pkg_from_apk_dir_path(char *pkg, const char *path);

#endif
