#pragma once
#include <map>
#include <string>
/** Sets the properties reported to this (guest) process; installs the libc hook on first use. */
bool virtual_spoof_set(const std::map<std::string, std::string> &props);
