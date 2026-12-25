/*
 * Before 5.10 there is no swappable "struct selinux_policy": the loaded policy
 * lives inside selinux_state.ss and is protected by ss->policy_rwlock.
 * Include this after the SELinux headers.
 */
#ifndef __KSU_LEGACY_SELINUX_H
#define __KSU_LEGACY_SELINUX_H

#include <linux/version.h>
#include "security.h"
#include "ss/services.h"

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 10, 0)
#define ksu_policy_read_lock() read_lock(&selinux_state.ss->policy_rwlock)
#define ksu_policy_read_unlock() read_unlock(&selinux_state.ss->policy_rwlock)
#define ksu_live_policy() (selinux_state.ss)
#define ksu_status_lock (selinux_state.ss->status_lock)
#define ksu_status_page (selinux_state.ss->status_page)
#else
#define ksu_policy_read_lock() rcu_read_lock()
#define ksu_policy_read_unlock() rcu_read_unlock()
#define ksu_live_policy() rcu_dereference(selinux_state.policy)
#define ksu_status_lock (selinux_state.status_lock)
#define ksu_status_page (selinux_state.status_page)
#endif

#if LINUX_VERSION_CODE < KERNEL_VERSION(5, 9, 0)
#ifndef symtab_search
#define symtab_search(s, name) hashtab_search((s)->table, name)
#define symtab_insert(s, name, datum) hashtab_insert((s)->table, name, datum)
#endif
#endif

#endif
