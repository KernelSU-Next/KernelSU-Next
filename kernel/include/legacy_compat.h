/* Force-included: small APIs that appeared after Linux 4.19. */
#ifndef __KSU_LEGACY_COMPAT_H
#define __KSU_LEGACY_COMPAT_H

#include <linux/version.h>
#include <linux/build_bug.h>

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 1, 0)
#ifndef static_assert
#define static_assert(expr, ...) _Static_assert(expr, #expr)
#endif
#endif

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
#define TWA_RESUME true
#endif

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 10, 0)
/* the loaded policy is selinux_state.ss here, see legacy_selinux.h */
#define selinux_policy selinux_ss
#endif

#endif
