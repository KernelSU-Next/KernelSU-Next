/* SPDX-License-Identifier: GPL-2.0-only */
/*
 * sus_path_publish.h - pure publish classification, key hashing/normalization,
 * and mode-transition helpers for sus_path
 *
 * Kept free of kernel locks, lists, and VFS state so both sus_path.c and host
 * unit tests exercise the exact same decision logic.
 *
 * Key scope: registered paths are matched globally by their normalized path
 * text (trailing slashes stripped, "/" preserved), matching upstream SUSFS's
 * target_pathname contract; mount/cwd namespaces are not part of the key.
 */

#ifndef __SUS_PATH_PUBLISH_H
#define __SUS_PATH_PUBLISH_H

#ifdef __KERNEL__
#include <linux/types.h>
#include <linux/string.h>
#else
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>
#endif

#define SUS_PATH_KEY_GEN_BUCKETS 64u
#define SUS_PATH_PERM_MASK 0777u

enum sus_path_norm_rc {
	SUS_PATH_NORM_OK = 0,
	SUS_PATH_NORM_EMPTY,
	SUS_PATH_NORM_TOO_LONG,
};

/* Normalize a registered path key by stripping trailing slashes while keeping "/".
 * Rejects empty strings and normalized keys that cannot fit in @dst_size bytes
 * (including the NUL terminator) so long paths never silently truncate and collide.
 * @dst may be NULL for validation-only checks; @dst may also alias @path.
 */
static inline enum sus_path_norm_rc
sus_path_normalize_key(const char *path, char *dst, size_t dst_size,
		       unsigned int *out_len)
{
	size_t n;

	if (!path || !*path)
		return SUS_PATH_NORM_EMPTY;

	n = strlen(path);
	while (n > 1 && path[n - 1] == '/')
		n--;

	if (dst_size == 0 || n >= dst_size)
		return SUS_PATH_NORM_TOO_LONG;

	if (dst) {
		memmove(dst, path, n);
		dst[n] = '\0';
	}
	if (out_len)
		*out_len = (unsigned int)n;
	return SUS_PATH_NORM_OK;
}

/* Deterministic bucket index for per-key publication generation tracking.
 * Strips trailing slashes identically to sus_path_normalize_key() so raw and
 * normalized spellings of the same path map to the same bucket. */
static inline unsigned int sus_path_key_bucket(const char *path)
{
	unsigned int h = 2166136261u;
	size_t i, n;

	if (!path || !*path)
		return 0;
	n = strlen(path);
	while (n > 1 && path[n - 1] == '/')
		n--;
	for (i = 0; i < n; i++) {
		h ^= (unsigned char)path[i];
		h *= 16777619u;
	}
	return h & (SUS_PATH_KEY_GEN_BUCKETS - 1u);
}

/* Pure mode-bit computations paired with cmpxchg loops in sus_path.c. */
static inline bool
sus_path_mode_relax_next(unsigned int cur_mode, unsigned int *desired_out)
{
	if ((cur_mode & SUS_PATH_PERM_MASK) == SUS_PATH_PERM_MASK)
		return false;
	*desired_out = (cur_mode & ~SUS_PATH_PERM_MASK) | SUS_PATH_PERM_MASK;
	return true;
}

static inline bool
sus_path_mode_restore_next(unsigned int cur_mode, unsigned int orig_mode,
			   unsigned int *desired_out)
{
	if (!orig_mode || (cur_mode & SUS_PATH_PERM_MASK) != SUS_PATH_PERM_MASK)
		return false;
	*desired_out = (cur_mode & ~SUS_PATH_PERM_MASK) |
		       (orig_mode & SUS_PATH_PERM_MASK);
	return true;
}

enum sus_path_publish_action {
	SUS_PATH_PUB_INSERT = 0,
	SUS_PATH_PUB_PROMOTE_SLOT,
	SUS_PATH_PUB_KEEP_EXISTING,
	SUS_PATH_PUB_ENOSPC,
	SUS_PATH_PUB_CONFLICT,
	SUS_PATH_PUB_RETRY_LOOKUP,
};

struct sus_path_publish_req {
	bool cand_resolved;
	bool cand_self_protect;
	bool has_target_slot;
	/* True if any ordinary commit or removal touched this normalized path's
	 * generation bucket after the caller started its kern_path() lookup. */
	bool key_gen_changed;
	unsigned int cur_total;
	unsigned int cur_user;
	unsigned int max_entries;
};

struct sus_path_publish_entry_info {
	bool same_slot;
	bool same_path;
	bool same_inode;
	bool resolved;
	bool self_protect;
};

struct sus_path_publish_scan {
	bool have_same_class_inode_owner;
	bool have_other_class_inode_owner;
	bool have_same_path_pending;
	unsigned int stale_resolved;
	unsigned int same_path_pending;
};

struct sus_path_publish_plan {
	enum sus_path_publish_action action;
	unsigned int retire_resolved;
	unsigned int retire_pending;
	unsigned int retire_total;
	unsigned int new_total;
	unsigned int new_user;
	int pending_delta;
};

static inline void
sus_path_publish_scan_init(struct sus_path_publish_scan *scan)
{
	memset(scan, 0, sizeof(*scan));
}

static inline void
sus_path_publish_scan_step(struct sus_path_publish_scan *scan,
			   const struct sus_path_publish_req *req,
			   const struct sus_path_publish_entry_info *info)
{
	if (req->cand_resolved && info->same_inode) {
		if (info->self_protect == req->cand_self_protect)
			scan->have_same_class_inode_owner = true;
		else
			scan->have_other_class_inode_owner = true;
	}

	/* Self-protect entries are never candidates for replacement or pending merge. */
	if (info->self_protect)
		return;

	if (!info->same_path)
		return;

	if (!info->resolved) {
		scan->have_same_path_pending = true;
		scan->same_path_pending++;
	} else if (req->cand_resolved && !req->cand_self_protect && !info->same_inode) {
		scan->stale_resolved++;
	}
}

static inline void
sus_path_publish_decide(const struct sus_path_publish_req *req,
			const struct sus_path_publish_scan *scan,
			struct sus_path_publish_plan *plan)
{
	bool have_any_owner;
	unsigned int retire_resolved;
	unsigned int retire_pending;
	unsigned int retire_total;
	unsigned int after_retire_total;
	unsigned int after_retire_user;

	memset(plan, 0, sizeof(*plan));
	plan->new_total = req->cur_total;
	plan->new_user = req->cur_user;

	/* Self-protect rules stay isolated: never retire other entries, and refuse
	 * to report success if an ordinary entry already owns the inode (ordinary
	 * rules are weaker and removable by clear/del). */
	if (req->cand_self_protect) {
		if (scan->have_same_class_inode_owner) {
			plan->action = SUS_PATH_PUB_KEEP_EXISTING;
			return;
		}
		if (scan->have_other_class_inode_owner) {
			plan->action = SUS_PATH_PUB_CONFLICT;
			return;
		}
		if (req->cur_total >= req->max_entries) {
			plan->action = SUS_PATH_PUB_ENOSPC;
			return;
		}
		plan->action = SUS_PATH_PUB_INSERT;
		plan->new_total = req->cur_total + 1;
		return;
	}

	/* Ordinary pending rule (ADD_SUS_PATH_LOOP on -ENOENT): deduplicate against
	 * an existing pending entry for the same path; if the path's generation
	 * changed during lookup, retry kern_path() before inserting a new pending
	 * slot so a stale -ENOENT cannot race ahead of a newer resolved publish.
	 */
	if (!req->cand_resolved) {
		if (scan->have_same_path_pending) {
			plan->action = SUS_PATH_PUB_KEEP_EXISTING;
			return;
		}
		if (req->cur_total >= req->max_entries) {
			plan->action = SUS_PATH_PUB_ENOSPC;
			return;
		}
		if (req->key_gen_changed) {
			plan->action = SUS_PATH_PUB_RETRY_LOOKUP;
			return;
		}
		plan->action = SUS_PATH_PUB_INSERT;
		plan->new_total = req->cur_total + 1;
		plan->new_user = req->cur_user + 1;
		plan->pending_delta = 1;
		return;
	}

	/* An existing owner of either class already pins and hides this inode from
	 * non-root apps; ordinary adds/resolver treat both as satisfied without
	 * touching a self-protect entry. */
	have_any_owner = scan->have_same_class_inode_owner ||
			 scan->have_other_class_inode_owner;

	/* Pending-resolver commit for an already-resident ordinary pending slot.
	 * On PROMOTE_SLOT the resolver detaches the old pending slot (to be freed
	 * after the RCU grace period) and inserts a freshly initialized immutable
	 * resolved entry, so net node counts match in-place promotion while RCU
	 * readers never observe mutated fields. */
	if (req->has_target_slot) {
		if (req->key_gen_changed) {
			plan->action = SUS_PATH_PUB_RETRY_LOOKUP;
			return;
		}
		retire_resolved = scan->stale_resolved;
		retire_pending = scan->same_path_pending;
		retire_total = retire_resolved + retire_pending;
		after_retire_total = (req->cur_total >= retire_total)
				     ? (req->cur_total - retire_total) : 0;
		after_retire_user = (req->cur_user >= retire_total)
				    ? (req->cur_user - retire_total) : 0;
		plan->retire_resolved = retire_resolved;
		plan->retire_pending = retire_pending;
		plan->retire_total = retire_total;
		plan->pending_delta = -(int)scan->same_path_pending;
		if (have_any_owner) {
			plan->action = SUS_PATH_PUB_KEEP_EXISTING;
			plan->new_total = after_retire_total;
			plan->new_user = after_retire_user;
		} else {
			plan->action = SUS_PATH_PUB_PROMOTE_SLOT;
			plan->new_total = after_retire_total + 1;
			plan->new_user = after_retire_user + 1;
		}
		return;
	}

	/* Ordinary resolved direct add (supercall or /proc/susfs_path / hide_list). */
	retire_resolved = scan->stale_resolved;
	retire_pending = scan->same_path_pending;
	retire_total = retire_resolved + retire_pending;
	after_retire_total = (req->cur_total >= retire_total)
			     ? (req->cur_total - retire_total) : 0;
	after_retire_user = (req->cur_user >= retire_total)
			    ? (req->cur_user - retire_total) : 0;

	if (!have_any_owner && after_retire_total >= req->max_entries) {
		plan->action = SUS_PATH_PUB_ENOSPC;
		return;
	}

	/* If any ordinary operation on this key committed after our lookup started,
	 * refuse any table mutation (insert or retire) and ask the caller to redo
	 * kern_path().  Pure no-op idempotent hits (have_any_owner && retire_total == 0)
	 * mutate nothing and can complete without contention. */
	if (req->key_gen_changed && (!have_any_owner || retire_total > 0)) {
		plan->action = SUS_PATH_PUB_RETRY_LOOKUP;
		return;
	}

	if (have_any_owner) {
		plan->action = SUS_PATH_PUB_KEEP_EXISTING;
		plan->retire_resolved = retire_resolved;
		plan->retire_pending = retire_pending;
		plan->retire_total = retire_total;
		plan->new_total = after_retire_total;
		plan->new_user = after_retire_user;
		plan->pending_delta = -(int)retire_pending;
		return;
	}

	plan->action = SUS_PATH_PUB_INSERT;
	plan->retire_resolved = retire_resolved;
	plan->retire_pending = retire_pending;
	plan->retire_total = retire_total;
	plan->new_total = after_retire_total + 1;
	plan->new_user = after_retire_user + 1;
	plan->pending_delta = -(int)retire_pending;
}

static inline bool
sus_path_publish_should_retire(enum sus_path_publish_action action,
			       bool cand_resolved,
			       bool cand_self_protect,
			       const struct sus_path_publish_entry_info *info)
{
	if (action == SUS_PATH_PUB_ENOSPC ||
	    action == SUS_PATH_PUB_CONFLICT ||
	    action == SUS_PATH_PUB_RETRY_LOOKUP)
		return false;
	if (!cand_resolved || cand_self_protect)
		return false;
	if (info->self_protect || !info->same_path)
		return false;
	if (info->same_inode)
		return false;
	return true;
}

#endif /* __SUS_PATH_PUBLISH_H */
