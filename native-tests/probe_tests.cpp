// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors.
#include "probe_engine.h"

#include <array>
#include <atomic>
#include <chrono>
#include <cstring>
#include <future>
#include <iostream>
#include <limits>
#include <random>
#include <stdexcept>
#include <thread>

#include <arpa/inet.h>
#include <linux/errqueue.h>
#include <netinet/in.h>
#include <unistd.h>

namespace {
int checks = 0;
void check(bool condition, const char* message) {
    ++checks;
    if (!condition) throw std::runtime_error(message);
}

struct BoundSocket {
    int socket = -1;
    int port = 0;
    BoundSocket(int family, int type) {
        socket = ::socket(family, type | SOCK_CLOEXEC, 0);
        if (socket < 0) throw std::runtime_error("Test socket creation failed");
        if (family == AF_INET) {
            sockaddr_in address{};
            address.sin_family = AF_INET;
            address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
            if (::bind(socket, reinterpret_cast<sockaddr*>(&address), sizeof(address)) < 0) throw std::runtime_error("IPv4 test bind failed");
            socklen_t size = sizeof(address);
            ::getsockname(socket, reinterpret_cast<sockaddr*>(&address), &size);
            port = ntohs(address.sin_port);
        } else {
            sockaddr_in6 address{};
            address.sin6_family = AF_INET6;
            address.sin6_addr = in6addr_loopback;
            if (::bind(socket, reinterpret_cast<sockaddr*>(&address), sizeof(address)) < 0) throw std::runtime_error("IPv6 test bind failed");
            socklen_t size = sizeof(address);
            ::getsockname(socket, reinterpret_cast<sockaddr*>(&address), &size);
            port = ntohs(address.sin6_port);
        }
    }
    ~BoundSocket() { if (socket >= 0) ::close(socket); }
    void close() { if (socket >= 0) ::close(socket); socket = -1; }
};

mtr::Request request(int family, int protocol, int port = 443) {
    mtr::Request value;
    value.address = family == 4 ? "127.0.0.1" : "::1";
    value.family = family;
    value.protocol = protocol;
    value.port = port;
    value.ttl = 10;
    value.timeout_ms = 500;
    value.sequence = 391;
    return value;
}

struct ErrorMessage {
    alignas(cmsghdr) std::array<std::uint8_t, CMSG_SPACE(sizeof(sock_extended_err) + sizeof(sockaddr_in6))> control{};
    sockaddr_storage destination{};
    msghdr message{};
    ErrorMessage(int family, unsigned char type, unsigned char code, const char* sender, int error_number) {
        message.msg_control = control.data();
        message.msg_controllen = control.size();
        message.msg_name = &destination;
        message.msg_namelen = family == 4 ? sizeof(sockaddr_in) : sizeof(sockaddr_in6);
        auto* header = reinterpret_cast<cmsghdr*>(control.data());
        header->cmsg_level = family == 4 ? IPPROTO_IP : IPPROTO_IPV6;
        header->cmsg_type = family == 4 ? IP_RECVERR : IPV6_RECVERR;
        header->cmsg_len = CMSG_LEN(sizeof(sock_extended_err) + (family == 4 ? sizeof(sockaddr_in) : sizeof(sockaddr_in6)));
        auto* error = reinterpret_cast<sock_extended_err*>(CMSG_DATA(header));
        error->ee_origin = static_cast<unsigned char>(family == 4 ? SO_EE_ORIGIN_ICMP : SO_EE_ORIGIN_ICMP6);
        error->ee_type = type;
        error->ee_code = code;
        error->ee_errno = static_cast<std::uint32_t>(error_number);
        if (family == 4) {
            auto* from = reinterpret_cast<sockaddr_in*>(error + 1);
            from->sin_family = AF_INET;
            ::inet_pton(AF_INET, sender, &from->sin_addr);
            auto* to = reinterpret_cast<sockaddr_in*>(&destination);
            to->sin_family = AF_INET;
            ::inet_pton(AF_INET, "127.0.0.1", &to->sin_addr);
        } else {
            auto* from = reinterpret_cast<sockaddr_in6*>(error + 1);
            from->sin6_family = AF_INET6;
            ::inet_pton(AF_INET6, sender, &from->sin6_addr);
            auto* to = reinterpret_cast<sockaddr_in6*>(&destination);
            to->sin6_family = AF_INET6;
            ::inet_pton(AF_INET6, "::1", &to->sin6_addr);
        }
    }
};

void parser_tests() {
    for (const int family : {4, 6}) {
        auto input = request(family, 2);
        const char* intermediate = family == 4 ? "192.0.2.1" : "2001:db8::1";
        ErrorMessage time_exceeded(family, static_cast<unsigned char>(family == 4 ? 11 : 3), 0, intermediate, EHOSTUNREACH);
        auto output = mtr::detail::decode_error(input, time_exceeded.message, nullptr, 0, 12.5);
        check(output && output->status == mtr::Status::Hop, "Time Exceeded should yield a hop");
        check(output->address == intermediate && output->rtt_ms == 12.5, "Hop attribution and RTT must be preserved");
        std::array<std::uint8_t, 8> udp_payload{'M', 'T', 'R', '1', 0, 0, 1, 135};
        check(mtr::detail::decode_error(input, time_exceeded.message, udp_payload.data(), udp_payload.size(), 0).has_value(), "UDP payload sequence should correlate");
        udp_payload[7] ^= 1;
        check(!mtr::detail::decode_error(input, time_exceeded.message, udp_payload.data(), udp_payload.size(), 0), "A delayed UDP error for another sequence must be rejected");

        const auto type = static_cast<unsigned char>(family == 4 ? 3 : 1);
        const auto code = static_cast<unsigned char>(family == 4 ? 3 : 4);
        ErrorMessage port_unreachable(family, type, code, input.address.c_str(), ECONNREFUSED);
        output = mtr::detail::decode_error(input, port_unreachable.message, nullptr, 0, 4.0);
        check(output && output->status == mtr::Status::Destination, "UDP port-unreachable from target confirms destination");
        ErrorMessage firewall_error(family, type, code, intermediate, ECONNREFUSED);
        output = mtr::detail::decode_error(input, firewall_error.message, nullptr, 0, 4.0);
        check(output && output->status == mtr::Status::Unreachable, "Intermediate port-unreachable must not invent destination");

        time_exceeded.message.msg_flags = MSG_CTRUNC;
        check(!mtr::detail::decode_error(input, time_exceeded.message, nullptr, 0, 0), "Truncated control data must be rejected");
        time_exceeded.message.msg_flags = 0;
        auto* header = reinterpret_cast<cmsghdr*>(time_exceeded.control.data());
        const auto saved = header->cmsg_len;
        header->cmsg_len = static_cast<std::size_t>(-1);
        check(!mtr::detail::decode_error(input, time_exceeded.message, nullptr, 0, 0), "Oversized cmsg length must be rejected");
        header->cmsg_len = 1;
        check(!mtr::detail::decode_error(input, time_exceeded.message, nullptr, 0, 0), "Short cmsg header must be rejected");
        header->cmsg_len = saved;

        auto wrong_destination = input;
        wrong_destination.address = intermediate;
        check(!mtr::detail::decode_error(wrong_destination, time_exceeded.message, nullptr, 0, 0), "Error for another target must be ignored");

        auto echo = input;
        echo.protocol = 1;
        std::array<std::uint8_t, 8> quoted{};
        quoted[0] = static_cast<std::uint8_t>(family == 4 ? 8 : 128);
        quoted[6] = static_cast<std::uint8_t>(echo.sequence >> 8);
        quoted[7] = static_cast<std::uint8_t>(echo.sequence);
        check(mtr::detail::decode_error(echo, time_exceeded.message, quoted.data(), quoted.size(), 0).has_value(), "Matching ICMP quote should be accepted");
        quoted[7] ^= 1;
        check(!mtr::detail::decode_error(echo, time_exceeded.message, quoted.data(), quoted.size(), 0), "Different ICMP sequence must be ignored");

        auto* error = reinterpret_cast<sock_extended_err*>(CMSG_DATA(header));
        error->ee_origin = SO_EE_ORIGIN_LOCAL;
        error->ee_errno = EMSGSIZE;
        output = mtr::detail::decode_error(input, time_exceeded.message, nullptr, 0, 0);
        check(output && output->status == mtr::Status::LocalError && output->rtt_ms < 0, "Local errors must not become network replies");
    }
    mtr::Result escaped;
    escaped.detail = "quote\" slash\\ newline\n";
    escaped.rtt_ms = std::numeric_limits<double>::quiet_NaN();
    const auto json = escaped.json();
    check(json.find("quote\\\" slash\\\\ newline\\u000a") != std::string::npos, "JSON escaping must preserve control characters safely");
    check(json.find("nan") == std::string::npos, "JSON must not contain NaN");
}

void loopback_tests() {
    const auto session = mtr::create_session(0);
    check(session != 0, "Session creation");
    for (const int family : {4, 6}) {
        BoundSocket listener(family == 4 ? AF_INET : AF_INET6, SOCK_STREAM);
        check(::listen(listener.socket, 2) == 0, "TCP listen");
        auto tcp = request(family, 3, listener.port);
        auto result = mtr::probe(session, tcp);
        check(result.status == mtr::Status::Destination && result.rtt_ms >= 0, "Open TCP port must accept connection");
        check(result.retransmissions_known, "Linux TCP_INFO should be reported");
        listener.close();
        result = mtr::probe(session, tcp);
        check(result.status == mtr::Status::Refused, "Closed TCP port must be a response, not loss");

        BoundSocket udp(family == 4 ? AF_INET : AF_INET6, SOCK_DGRAM);
        auto datagram = request(family, 2, udp.port);
        const auto before = std::chrono::steady_clock::now();
        result = mtr::probe(session, datagram);
        const auto duration = std::chrono::steady_clock::now() - before;
        check(result.status == mtr::Status::Timeout, "Silent open UDP port is not confirmation of destination failure");
        check(duration >= std::chrono::milliseconds(450) && duration < std::chrono::seconds(2), "Probe timeout must be bounded");
        BoundSocket sink(family == 4 ? AF_INET : AF_INET6, SOCK_DGRAM);
        auto fixed = request(family, 2, sink.port);
        fixed.stable_udp = true;
        const auto stable = mtr::create_session(0);
        int previous = 0;
        for (int ttl : {1, 2}) {
            fixed.ttl = ttl;
            fixed.sequence++;
            check(mtr::probe(stable, fixed).status == mtr::Status::Timeout, "Silent fixed-port UDP");
            sockaddr_storage peer{};
            socklen_t len = sizeof(peer);
            char packet[256];
            check(::recvfrom(sink.socket, packet, sizeof(packet), MSG_DONTWAIT,
                reinterpret_cast<sockaddr*>(&peer), &len) > 0, "UDP datagram delivered");
            int port = family == 4 ? reinterpret_cast<sockaddr_in*>(&peer)->sin_port :
                reinterpret_cast<sockaddr_in6*>(&peer)->sin6_port;
            check(port && (!previous || previous == port), "UDP source port stays fixed");
            previous = port;
        }
        mtr::destroy_session(stable);
        udp.close();
        result = mtr::probe(session, datagram);
        check(result.status == mtr::Status::Destination, "Closed UDP port should return target's ICMP port-unreachable");

        auto echo = request(family, 1);
        result = mtr::probe(session, echo);
        if ((result.status == mtr::Status::LocalError && (result.error_number == EACCES || result.error_number == EPERM)) || result.status == mtr::Status::Unsupported) {
            std::cout << "SKIP ICMP" << family << " host policy: " << result.detail << '\n';
        } else {
            if (result.status != mtr::Status::Destination) std::cerr << "ICMP result: " << result.json() << '\n';
            check(result.status == mtr::Status::Destination, "Rootless ICMP loopback echo must be correctly correlated");
        }
    }
    auto invalid = request(4, 1);
    invalid.address = "not-an-address";
    check(mtr::probe(session, invalid).status == mtr::Status::LocalError, "Invalid address rejected locally");
    invalid = request(6, 1);
    invalid.address = "fe80::1";
    check(mtr::probe(session, invalid).status == mtr::Status::LocalError, "Link-local scope is required");
    mtr::destroy_session(session);
    check(mtr::probe(session, request(4, 1)).status == mtr::Status::LocalError, "Destroyed handles are not dereferenced");
}

void malformed_control_stress() {
    // Reproducible adversarial ancillary buffers. Under ASan/UBSan this probes
    // the length/alignment guards rather than relying only on well-formed
    // kernel output. The actual allocation length always bounds controllen.
    std::mt19937 generator(0x4d545231U);
    for (int iteration = 0; iteration < 10000; ++iteration) {
        alignas(cmsghdr) std::array<std::uint8_t, 256> bytes{};
        for (auto& byte : bytes) byte = static_cast<std::uint8_t>(generator());
        auto input = request(iteration % 2 == 0 ? 4 : 6, iteration % 3 + 1);
        msghdr message{};
        message.msg_control = bytes.data();
        message.msg_controllen = generator() % (bytes.size() + 1);
        if (iteration % 3 == 0 && message.msg_controllen >= sizeof(cmsghdr)) {
            auto* header = reinterpret_cast<cmsghdr*>(bytes.data());
            header->cmsg_len = CMSG_LEN(sizeof(sock_extended_err)) + generator() % 48;
            header->cmsg_level = input.family == 4 ? IPPROTO_IP : IPPROTO_IPV6;
            header->cmsg_type = input.family == 4 ? IP_RECVERR : IPV6_RECVERR;
        }
        static_cast<void>(mtr::detail::decode_error(input, message, bytes.data(), bytes.size(), 1.0));
    }
    check(true, "Malformed ancillary stress completed");
}

void cancellation_test() {
    BoundSocket udp(AF_INET, SOCK_DGRAM);
    auto datagram = request(4, 2, udp.port);
    datagram.timeout_ms = 5000;
    const auto session = mtr::create_session(0);
    std::array<std::future<mtr::Result>, 8> pending;
    for (auto& value : pending) value = std::async(std::launch::async, [=] { return mtr::probe(session, datagram); });
    std::this_thread::sleep_for(std::chrono::milliseconds(80));
    const auto stopped = std::chrono::steady_clock::now();
    mtr::destroy_session(session);
    for (auto& value : pending) check(value.get().status == mtr::Status::Cancelled, "Destroy must safely cancel concurrent probes");
    check(std::chrono::steady_clock::now() - stopped < std::chrono::milliseconds(500), "Cancellation must be prompt");
    const auto other = mtr::create_session(0);
    mtr::cancel_session(other);
    check(mtr::probe(other, datagram).status == mtr::Status::Cancelled, "Pre-cancelled session must not send packets");
    mtr::destroy_session(other);
}
} // namespace

int main() {
    try {
        parser_tests();
        malformed_control_stress();
        loopback_tests();
        cancellation_test();
        std::cout << "PASS " << checks << " native checks (loopback only; no root/raw sockets)\n";
        return 0;
    } catch (const std::exception& error) {
        std::cerr << "FAIL after " << checks << " checks: " << error.what() << '\n';
        return 1;
    }
}
