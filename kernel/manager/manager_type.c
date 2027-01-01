#include <linux/compiler.h>
#include <linux/kernel.h>

#include "manager/manager_type.h"
#include "manager/apk_sign.h"
#include "uapi/feature.h"
#include "klog.h" // IWYU pragma: keep
#include "ksu.h"

const struct ksu_manager_profile ksu_manager_profiles[KSU_MANAGER_TYPE_COUNT] = {
	[KSU_MANAGER_OFFICIAL] = { "KernelSU", 0x33b,
		"c371061b19d8c7d7d6133c6a9bafe198fa944e50c1b31c9d8daa8d7f1fc2d2d6",
		KSU_MGR_OFFICIAL_VERSION, KSU_MGR_OFFICIAL_TAG "-builtin@whyred" },
	[KSU_MANAGER_KSUN] = { "KernelSU-Next", 0x3e6,
		"79e590113c4c4c0c222978e413a5faa801666957b1212a328e46c00c69821bf7",
		KERNEL_SU_VERSION, KERNEL_SU_VERSION_TAG },
	[KSU_MANAGER_SUKISU] = { "SukiSU", 0x35c,
		"947ae944f3de4ed4c21a7e4f7953ecf351bfa2b36239da37a34111ad29993eef",
		KSU_MGR_SUKISU_VERSION, KSU_MGR_SUKISU_TAG "-builtin@whyred" },
	[KSU_MANAGER_BAKASU] = { "BakaSU", 0x377,
		"d3469712b6214462764a1d8d3e5cbe1d6819a0b629791b9f4101867821f1df64",
		KSU_MGR_BAKASU_VERSION, KSU_MGR_BAKASU_TAG "-builtin@whyred" },
	[KSU_MANAGER_FINASU] = { "FinaSU", 0x2cc,
		"2d89b50aaf1db013c2b6738f973f48b62ea21a3a8d7216bfec3521065d448458",
		KSU_MGR_FINASU_VERSION, KSU_MGR_FINASU_TAG "-builtin@whyred" },
	[KSU_MANAGER_KAZESU] = { "KazeSU", 0x51c,
		"d91ed440459ff575f9bbdb0b294f8d679b1591a37538aafcf1d0073da5dbe968",
		KSU_MGR_KAZESU_VERSION, KSU_MGR_KAZESU_TAG "-builtin@whyred" },
	[KSU_MANAGER_YUKISU] = { "YukiSU", 0x2c6,
		"45bd30fe301b6a6ff798e0ae930606d5f443c16f078a95ec9d82d326498ed1c3",
		KSU_MGR_YUKISU_VERSION, KSU_MGR_YUKISU_TAG "-builtin@whyred" },
};

static int active_manager_type = KSU_MANAGER_UNKNOWN;

int ksu_manager_type(void)
{
	return READ_ONCE(active_manager_type);
}

void ksu_set_manager_type(int type)
{
	if (type < KSU_MANAGER_UNKNOWN || type >= KSU_MANAGER_TYPE_COUNT)
		type = KSU_MANAGER_UNKNOWN;
	if (READ_ONCE(active_manager_type) == type)
		return;
	WRITE_ONCE(active_manager_type, type);
	pr_info("active manager: %s\n",
		type == KSU_MANAGER_UNKNOWN ? "none" : ksu_manager_profiles[type].name);
}

const struct ksu_manager_profile *ksu_manager_profile(void)
{
	int type = ksu_manager_type();

	if (type == KSU_MANAGER_UNKNOWN)
		type = KSU_MANAGER_KSUN;
	return &ksu_manager_profiles[type];
}

u32 ksu_manager_feature_id(u32 id)
{
	switch (ksu_manager_type()) {
	case KSU_MANAGER_FINASU:
		if (id == 6) // AVC spoof
			return KSU_FEATURE_AVC_SPOOF;
		if (id == 7) // shell su, adb only
			return KSU_FEATURE_SHELL_SU_ADB_ONLY;
		break;
	case KSU_MANAGER_YUKISU:
		if (id == 108) // AVC spoof
			return KSU_FEATURE_AVC_SPOOF;
		break;
	default:
		break;
	}
	return id;
}
