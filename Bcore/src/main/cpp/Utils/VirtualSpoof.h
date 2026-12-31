#pragma once
void set_guest_adb_hidden(bool enabled);
void set_spoofed_property(const char* key, const char* value);
void set_guest_tunnel_dns(bool enabled);
void set_guest_resolv_path(const char* path);
bool guest_tunnel_dns_enabled();
const char* guest_resolv_redirect(const char* path);
bool guest_resolv_denied(const char* path);
void set_guest_resolv_overlay(const char* path);
bool guest_resolv_file_guard_install();
bool guest_resolv_file_guard_active();
