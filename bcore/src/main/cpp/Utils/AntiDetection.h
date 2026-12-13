// Mi Parallel: native anti-virtualization hardening. Hides the parallel-space container from a guest process so that
// integrity-checked apps (banking, etc.) run. Installed per-guest from Java (NativeCore.enableAntiDetection) and only
// when the user's per-app "Bypass detection" toggle is on. No-op on x86_64 (Dobby is stubbed on that ABI).
#pragma once
#include <string>
#include <vector>

/**
 * Turns on native hardening for the current (guest) process.
 * @param guestPkg   the guest app's own package name — reported through /proc/self/cmdline.
 * @param hostPkg    Mi Parallel's package — scrubbed from /proc maps/mounts and blocked from file probes.
 * @param hideWords  extra substrings to scrub from /proc/self/{maps,mounts,mountinfo} and to block from file probes
 *                   (e.g. "blackbox", "niunaijun", "miparallel", the virtual-root path).
 */
void antidetect_enable(const std::string &guestPkg, const std::string &hostPkg,
                       const std::vector<std::string> &hideWords);
