#ifndef __KSU_H_MANAGER_TYPE
#define __KSU_H_MANAGER_TYPE

#include <linux/types.h>

enum ksu_manager_type {
	KSU_MANAGER_UNKNOWN = -1,
	KSU_MANAGER_OFFICIAL,
	KSU_MANAGER_KSUN,
	KSU_MANAGER_SUKISU,
	KSU_MANAGER_BAKASU,
	KSU_MANAGER_FINASU,
	KSU_MANAGER_KAZESU,
	KSU_MANAGER_YUKISU,
	KSU_MANAGER_TYPE_COUNT,
};

struct ksu_manager_profile {
	const char *name;
	unsigned int cert_size;
	const char *cert_sha256;
	u32 version;
	const char *full_version;
};

// Returns the profile of the active manager, KernelSU-Next's when none is known.
const struct ksu_manager_profile *ksu_manager_profile(void);
int ksu_manager_type(void);
void ksu_set_manager_type(int type);

// Feature IDs differ between forks, translate the caller's ID to ours.
u32 ksu_manager_feature_id(u32 id);

// Find out which manager is installed before userspace restores its features.
void ksu_identify_manager(void);

#endif
