#ifndef __KSU_PROC_HIDE_H
#define __KSU_PROC_HIDE_H

#include <linux/types.h>

/*
 * Return true when the symbol name belongs to KernelSU and the current
 * reader must not see it. Used by the /proc/kallsyms seq show path.
 */
bool ksu_kallsyms_hide(const char *name);

#endif /* __KSU_PROC_HIDE_H */
