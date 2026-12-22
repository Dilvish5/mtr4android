// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors.
#pragma once

#include <cstddef>
#include <cstdint>
#include <optional>
#include <string>
#include <sys/socket.h>

namespace mtr {

enum class Status {
    Hop, Destination, Refused, Timeout, Unreachable, LocalError, Unsupported, Cancelled
};

struct Result {
    Status status = Status::LocalError;
    std::string address;
    double rtt_ms = -1.0;
    int error_number = 0;
    int icmp_type = -1;
    int icmp_code = -1;
    int retransmissions = 0;
    bool retransmissions_known = false;
    std::string detail;

    std::string json() const;
};

struct Request {
    std::string address;
    int scope_id = 0;
    int family = 4;
    int protocol = 1; // 1: ICMP echo, 2: UDP, 3: TCP connect attempt.
    int port = 443;
    int ttl = 1;
    int timeout_ms = 1500;
    int sequence = 0;
    bool stable_udp = false;
};

// Registry IDs are opaque integers, never pointers exposed to Java. Destroy
// cancels outstanding work; in-flight calls keep the session alive themselves.
std::uint64_t create_session(std::uint64_t network_handle);
void cancel_session(std::uint64_t handle);
void destroy_session(std::uint64_t handle);
Result probe(std::uint64_t handle, const Request& request);

namespace detail {
// Exposed for deterministic tests of ancillary-data bounds and attribution.
// No implementation has been imported from an external traceroute project.
std::optional<Result> decode_error(const Request& request, const msghdr& message,
                                   const std::uint8_t* payload, std::size_t payload_size,
                                   double elapsed_ms);
const char* status_name(Status status);
std::string json_escape(const std::string& value);
} // namespace detail
} // namespace mtr
