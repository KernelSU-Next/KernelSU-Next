/* SPDX-License-Identifier: GPL-2.0-only */
/*
 * sus_path_index.h - pure hash bucket indexing and rule-fact matchers for sus_path
 *
 * Kept free of kernel locks, RCU primitives, and VFS structs so sus_path.c and
 * host differential tests run the exact same bucket math and match predicates.
 */

#ifndef __SUS_PATH_INDEX_H
#define __SUS_PATH_INDEX_H

#ifdef __KERNEL__
#include <linux/types.h>
#include <linux/string.h>
#else
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
typedef uint64_t u64;
#endif

#define SUS_PATH_HASH_BITS    9u
#define SUS_PATH_HASH_BUCKETS (1u << SUS_PATH_HASH_BITS) /* 512 buckets */

/* 64-bit golden-ratio multiplicative hash (matches Linux GOLDEN_RATIO_64). */
static inline unsigned int sus_path_hash_u64(u64 val)
{
	return (unsigned int)((val * 0x61C8864680B583EBULL) >>
			      (64u - SUS_PATH_HASH_BITS));
}

static inline unsigned int sus_path_ptr_bucket(const void *ptr)
{
	return sus_path_hash_u64((u64)(uintptr_t)ptr);
}

static inline unsigned int sus_path_ino_bucket(u64 ino)
{
	return sus_path_hash_u64(ino);
}

/* Pointer-bucket predicate for sus_path_rule_facts_inode():
 * exact inode pointer equality (covers ino == 0 and filesystems such as FUSE
 * whose i_ino may change after registration).  Never sets by_identity. */
static inline bool
sus_path_inode_ptr_matches(const void *entry_inode, const void *query_inode)
{
	return entry_inode != NULL && entry_inode == query_inode;
}

/* Inode-number-bucket predicate for sus_path_rule_facts_inode():
 * identity fallback when the inode pointer differs.  Requires non-zero ino and
 * either matching (dev, ino) or, for self_protect rules only, matching
 * (fs_type, ino) across mounts of the same filesystem type (e.g. /proc). */
static inline bool
sus_path_inode_identity_matches(const void *entry_inode, u64 entry_ino,
				u64 entry_dev, const void *entry_fs_type,
				bool entry_self_protect,
				const void *query_inode, u64 query_ino,
				u64 query_dev, const void *query_fs_type)
{
	if (!entry_inode || entry_inode == query_inode)
		return false;
	if (!entry_ino || entry_ino != query_ino)
		return false;
	if (entry_dev == query_dev)
		return true;
	return entry_self_protect && entry_fs_type != NULL &&
	       entry_fs_type == query_fs_type;
}

/* Dirent predicate for sus_path_rule_facts_dirent():
 * exact non-zero ino and exact basename match (no dev in dirent records). */
static inline bool
sus_path_dirent_entry_matches(u64 entry_ino, const char *entry_name,
			      u64 query_ino, const char *query_name)
{
	if (!entry_ino || !query_ino || entry_ino != query_ino)
		return false;
	if (!entry_name || !query_name)
		return false;
	return strcmp(entry_name, query_name) == 0;
}

/* Create-gate predicate for resolved targets (v->ino != 0 && v->s_dev != 0):
 * exact (dev, ino) equality on resolved entries only. */
static inline bool
sus_path_create_resolved_matches(const void *entry_inode, u64 entry_dev,
				 u64 entry_ino, u64 query_dev, u64 query_ino)
{
	if (!entry_inode || !entry_ino || !query_ino || !query_dev)
		return false;
	return entry_dev == query_dev && entry_ino == query_ino;
}

/* Create-gate predicate for absent targets (!v->ino || !v->s_dev):
 * exact stored path equality on pending entries only (no extra normalization). */
static inline bool
sus_path_create_pending_matches(const void *entry_inode, const char *entry_path,
				const char *query_path)
{
	if (entry_inode != NULL)
		return false;
	if (!entry_path || !entry_path[0] || !query_path || !query_path[0])
		return false;
	return strcmp(entry_path, query_path) == 0;
}

#endif /* __SUS_PATH_INDEX_H */
