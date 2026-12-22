// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors.
//
// An original implementation using public Linux/Android socket APIs. In
// particular, TCP probes use the SYN_SENT ICMP error queue supported by modern
// kernels, not raw sockets. A TCP probe is a CONNECT ATTEMPT: the kernel may
// retransmit SYN, so its success rate is not raw single-packet delivery rate.

#include "probe_engine.h"

#include <algorithm>
#include <array>
#include <atomic>
#include <cerrno>
#include <chrono>
#include <ctime>
#include <cmath>
#include <cstring>
#include <iomanip>
#include <limits>
#include <locale>
#include <memory>
#include <mutex>
#include <sstream>
#include <unordered_map>

#include <arpa/inet.h>
#include <fcntl.h>
#include <linux/errqueue.h>
#include <netinet/in.h>
#include <netinet/tcp.h>
#include <poll.h>
#include <sys/random.h>
#include <unistd.h>

#ifdef __ANDROID__
#include <android/multinetwork.h>
#endif

namespace mtr {
namespace {

using Clock = std::chrono::steady_clock;
constexpr int kPollSliceMs = 40;
constexpr int kMaxConcurrentProbes = 64;
constexpr std::size_t kMaxDetail = 256;

struct Session {
    explicit Session(std::uint64_t network) : network_handle(network) {
        // Nonce is for rejecting unrelated echo replies, not authentication.
        const auto length = ::getrandom(&nonce, sizeof(nonce), GRND_NONBLOCK);
        if (length != static_cast<ssize_t>(sizeof(nonce))) {
            nonce = static_cast<std::uint64_t>(Clock::now().time_since_epoch().count());
        }
    }
    ~Session() { if (udp_fd >= 0) ::close(udp_fd); }
    std::mutex udp_mutex;
    int udp_fd = -1;
    std::uint64_t network_handle;
    std::uint64_t nonce = 0;
    std::atomic<bool> cancelled{false};
    std::atomic<int> active_probes{0};
};

std::mutex sessions_mutex;
std::unordered_map<std::uint64_t, std::shared_ptr<Session>> sessions;
std::atomic<std::uint64_t> next_handle{1};

std::shared_ptr<Session> find_session(std::uint64_t handle) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    const auto found = sessions.find(handle);
    return found == sessions.end() ? nullptr : found->second;
}

class Socket {
public:
    explicit Socket(int fd) : fd_(fd) {}
    ~Socket() { if (fd_ >= 0) ::close(fd_); }
    Socket(const Socket&) = delete;
    Socket& operator=(const Socket&) = delete;
    int get() const { return fd_; }
private:
    int fd_;
};

struct ActiveProbe {
    explicit ActiveProbe(Session& session) : session_(session) {
        previous_ = session_.active_probes.fetch_add(1);
    }
    ~ActiveProbe() { session_.active_probes.fetch_sub(1); }
    bool allowed() const { return previous_ < kMaxConcurrentProbes; }
private:
    Session& session_;
    int previous_ = 0;
};

Result simple(Status status, const std::string& explanation, int error = 0) {
    Result result;
    result.status = status;
    result.detail = explanation.substr(0, kMaxDetail);
    result.error_number = error;
    return result;
}

bool unsupported_error(int error) {
    return error == EPROTONOSUPPORT || error == EAFNOSUPPORT ||
           error == ESOCKTNOSUPPORT || error == ENOPROTOOPT ||
           error == EOPNOTSUPP;
}

Result api_error(const char* operation, int error) {
    return simple(unsupported_error(error) ? Status::Unsupported : Status::LocalError,
                  std::string(operation) + ": " + std::strerror(error), error);
}

// A kernel receive timestamp uses realtime. Keep monotonic elapsed time for
// deadlines and fall back to it on unsupported sockets or clock discontinuities.
struct ProbeStart {
    Clock::time_point mono;
    timespec wall{};
    ProbeStart() : mono(Clock::now()) { ::clock_gettime(CLOCK_REALTIME, &wall); }
};

double elapsed_ms(const ProbeStart& started) {
    return std::chrono::duration<double, std::milli>(Clock::now() - started.mono).count();
}

double receive_ms(const ProbeStart& start, msghdr& msg) {
    const double observed = elapsed_ms(start);
#ifdef SO_TIMESTAMPNS
    if (msg.msg_flags & MSG_CTRUNC) return observed;
    timespec now{};
    if (::clock_gettime(CLOCK_REALTIME, &now) != 0) return observed;
    const auto since = [&](const timespec& t) {
        return (static_cast<double>(t.tv_sec) - static_cast<double>(start.wall.tv_sec)) * 1000.0
            + static_cast<double>(t.tv_nsec - start.wall.tv_nsec) / 1000000.0;
    };
    if (std::abs(since(now) - observed) > 1.0) return observed;
    for (auto* c = CMSG_FIRSTHDR(&msg); c; c = CMSG_NXTHDR(&msg, c)) {
        if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SO_TIMESTAMPNS ||
            c->cmsg_len != CMSG_LEN(sizeof(timespec))) continue;
        timespec arrival{};
        std::memcpy(&arrival, CMSG_DATA(c), sizeof(arrival));
        const double value = since(arrival);
        if (value >= 0.0 && value <= observed) return value;
    }
#endif
    return observed;
}

std::size_t socket_length(socklen_t length) {
    // Android's 32-bit ABI uses a signed socklen_t; its 64-bit ABI does not.
    return length > 0 ? static_cast<std::size_t>(length) : 0;
}

bool parse_target(const Request& request, sockaddr_storage& storage, socklen_t& size) {
    std::memset(&storage, 0, sizeof(storage));
    if (request.family == 4) {
        auto* target = reinterpret_cast<sockaddr_in*>(&storage);
        target->sin_family = AF_INET;
        target->sin_port = request.protocol == 1 ? 0 : htons(static_cast<std::uint16_t>(request.port));
        size = sizeof(*target);
        return ::inet_pton(AF_INET, request.address.c_str(), &target->sin_addr) == 1;
    }
    if (request.family == 6) {
        auto* target = reinterpret_cast<sockaddr_in6*>(&storage);
        target->sin6_family = AF_INET6;
        target->sin6_port = request.protocol == 1 ? 0 : htons(static_cast<std::uint16_t>(request.port));
        target->sin6_scope_id = static_cast<std::uint32_t>(request.scope_id);
        size = sizeof(*target);
        return ::inet_pton(AF_INET6, request.address.c_str(), &target->sin6_addr) == 1 &&
               !IN6_IS_ADDR_V4MAPPED(&target->sin6_addr);
    }
    return false;
}

std::string numeric_address(const sockaddr* address, std::size_t size) {
    if (address == nullptr || size < sizeof(sa_family_t)) return {};
    char text[INET6_ADDRSTRLEN] = {};
    if (address->sa_family == AF_INET && size >= sizeof(sockaddr_in)) {
        sockaddr_in copy{};
        std::memcpy(&copy, address, sizeof(copy));
        if (::inet_ntop(AF_INET, &copy.sin_addr, text, sizeof(text)) != nullptr) return text;
    } else if (address->sa_family == AF_INET6 && size >= sizeof(sockaddr_in6)) {
        sockaddr_in6 copy{};
        std::memcpy(&copy, address, sizeof(copy));
        if (::inet_ntop(AF_INET6, &copy.sin6_addr, text, sizeof(text)) != nullptr) return text;
    }
    return {};
}

bool same_address(const sockaddr* left, std::size_t left_size,
                  const sockaddr* right, std::size_t right_size) {
    if (left == nullptr || right == nullptr || left_size < sizeof(sa_family_t) ||
        right_size < sizeof(sa_family_t) || left->sa_family != right->sa_family) return false;
    if (left->sa_family == AF_INET && left_size >= sizeof(sockaddr_in) && right_size >= sizeof(sockaddr_in)) {
        sockaddr_in a{}, b{};
        std::memcpy(&a, left, sizeof(a));
        std::memcpy(&b, right, sizeof(b));
        return a.sin_addr.s_addr == b.sin_addr.s_addr;
    }
    if (left->sa_family == AF_INET6 && left_size >= sizeof(sockaddr_in6) && right_size >= sizeof(sockaddr_in6)) {
        sockaddr_in6 a{}, b{};
        std::memcpy(&a, left, sizeof(a));
        std::memcpy(&b, right, sizeof(b));
        return std::memcmp(&a.sin6_addr, &b.sin6_addr, sizeof(in6_addr)) == 0;
    }
    return false;
}

void write16(std::uint8_t* output, std::uint16_t value) {
    output[0] = static_cast<std::uint8_t>(value >> 8);
    output[1] = static_cast<std::uint8_t>(value);
}

std::uint16_t read16(const std::uint8_t* input) {
    return static_cast<std::uint16_t>((static_cast<unsigned>(input[0]) << 8) | input[1]);
}

void write32(std::uint8_t* output, std::uint32_t value) {
    for (int i = 0; i != 4; ++i) output[i] = static_cast<std::uint8_t>(value >> (24 - i * 8));
}

void write64(std::uint8_t* output, std::uint64_t value) {
    for (int i = 0; i != 8; ++i) output[i] = static_cast<std::uint8_t>(value >> (56 - i * 8));
}

std::uint16_t checksum(const std::uint8_t* data, std::size_t size) {
    std::uint32_t sum = 0;
    for (std::size_t i = 0; i < size; i += 2) {
        sum += static_cast<std::uint32_t>(data[i]) << 8;
        if (i + 1 < size) sum += data[i + 1];
    }
    while (sum >> 16) sum = (sum & 0xffffU) + (sum >> 16);
    return static_cast<std::uint16_t>(~sum);
}

std::array<std::uint8_t, 24> make_payload(const Session& session, const Request& request) {
    std::array<std::uint8_t, 24> bytes{};
    bytes[0] = 'M'; bytes[1] = 'T'; bytes[2] = 'R'; bytes[3] = '1';
    write32(bytes.data() + 4, static_cast<std::uint32_t>(request.sequence));
    write64(bytes.data() + 8, session.nonce);
    write64(bytes.data() + 16, static_cast<std::uint64_t>(Clock::now().time_since_epoch().count()));
    return bytes;
}

void add_tcp_info(int socket, Result& result) {
    tcp_info info{};
    socklen_t size = sizeof(info);
    constexpr std::size_t required = offsetof(tcp_info, tcpi_total_retrans) + sizeof(info.tcpi_total_retrans);
    if (::getsockopt(socket, IPPROTO_TCP, TCP_INFO, &info, &size) == 0 && socket_length(size) >= required) {
        result.retransmissions_known = true;
        result.retransmissions = static_cast<int>(std::min<std::uint32_t>(
            info.tcpi_total_retrans, static_cast<std::uint32_t>(std::numeric_limits<int>::max())));
    }
}

std::optional<Result> read_error(int socket, const Request& request, const ProbeStart& started) {
    // A received ICMP message may quote a truncated original datagram. The
    // kernel first matches it to this probe's dedicated socket; we additionally
    // validate original destination and ICMP sequence where available.
    for (int count = 0; count < 8; ++count) {
        std::array<std::uint8_t, 2048> data{};
        alignas(cmsghdr) std::array<std::uint8_t, 512> ancillary{};
        sockaddr_storage original_destination{};
        iovec buffer{data.data(), data.size()};
        msghdr message{};
        message.msg_name = &original_destination;
        message.msg_namelen = sizeof(original_destination);
        message.msg_iov = &buffer;
        message.msg_iovlen = 1;
        message.msg_control = ancillary.data();
        message.msg_controllen = ancillary.size();
        const auto received = ::recvmsg(socket, &message, MSG_ERRQUEUE | MSG_DONTWAIT);
        if (received < 0) {
            if (errno == EINTR) continue;
            return std::nullopt;
        }
        const auto size = std::min<std::size_t>(static_cast<std::size_t>(received), data.size());
        auto result = detail::decode_error(request, message, data.data(), size, receive_ms(started, message));
        if (result.has_value()) return result;
    }
    return std::nullopt;
}

} // namespace

namespace detail {

const char* status_name(Status status) {
    switch (status) {
        case Status::Hop: return "HOP";
        case Status::Destination: return "DESTINATION";
        case Status::Refused: return "REFUSED";
        case Status::Timeout: return "TIMEOUT";
        case Status::Unreachable: return "UNREACHABLE";
        case Status::LocalError: return "LOCAL_ERROR";
        case Status::Unsupported: return "UNSUPPORTED";
        case Status::Cancelled: return "CANCELLED";
    }
    return "LOCAL_ERROR";
}

std::string json_escape(const std::string& value) {
    std::ostringstream output;
    constexpr char hex[] = "0123456789abcdef";
    for (const auto c : value) {
        const auto byte = static_cast<unsigned char>(c);
        if (byte == '"' || byte == '\\') output << '\\' << c;
        else if (byte < 0x20 || byte >= 0x7f) {
            // All engine strings are ASCII. Escape unexpected bytes as JSON
            // code points to keep JNI NewStringUTF independent of locale.
            output << "\\u00" << hex[byte >> 4] << hex[byte & 15];
        } else output << c;
    }
    return output.str();
}

std::optional<Result> decode_error(const Request& request, const msghdr& message,
                                   const std::uint8_t* payload, std::size_t payload_size,
                                   double elapsed) {
    if ((message.msg_flags & MSG_CTRUNC) != 0 || message.msg_control == nullptr ||
        message.msg_controllen < sizeof(cmsghdr)) return std::nullopt;

    sockaddr_storage expected{};
    socklen_t expected_size = 0;
    if (!parse_target(request, expected, expected_size)) return std::nullopt;
    if (message.msg_name != nullptr && socket_length(message.msg_namelen) >= sizeof(sa_family_t)) {
        const auto* original = static_cast<const sockaddr*>(message.msg_name);
        if ((original->sa_family == AF_INET || original->sa_family == AF_INET6) &&
            !same_address(original, socket_length(message.msg_namelen),
                          reinterpret_cast<const sockaddr*>(&expected), socket_length(expected_size))) return std::nullopt;
    }

    // Walk manually so malformed length fields can never escape the supplied
    // control buffer. memcpy avoids alignment assumptions about packet memory.
    const auto* bytes = static_cast<const std::uint8_t*>(message.msg_control);
    std::size_t offset = 0;
    while (offset <= message.msg_controllen - sizeof(cmsghdr)) {
        cmsghdr header{};
        std::memcpy(&header, bytes + offset, sizeof(header));
        const std::size_t header_size = CMSG_LEN(0);
        if (header.cmsg_len < header_size || header.cmsg_len > message.msg_controllen - offset) return std::nullopt;
        const bool correct_type = request.family == 4
            ? header.cmsg_level == IPPROTO_IP && header.cmsg_type == IP_RECVERR
            : header.cmsg_level == IPPROTO_IPV6 && header.cmsg_type == IPV6_RECVERR;
        if (correct_type && header.cmsg_len - header_size >= sizeof(sock_extended_err)) {
            sock_extended_err error{};
            const auto* error_bytes = bytes + offset + header_size;
            std::memcpy(&error, error_bytes, sizeof(error));
            if (error.ee_origin == SO_EE_ORIGIN_LOCAL) {
                return simple(Status::LocalError, "Local network stack: " + std::string(std::strerror(static_cast<int>(error.ee_errno))),
                              static_cast<int>(error.ee_errno));
            }
            const bool remote_origin = request.family == 4
                ? error.ee_origin == SO_EE_ORIGIN_ICMP
                : error.ee_origin == SO_EE_ORIGIN_ICMP6;
            if (!remote_origin) return std::nullopt;

            // Echo requests contain the sequence in their first eight bytes.
            // TCP error queues contain TCP headers, UDP queues contain payload;
            // those are already attributed by the dedicated socket's tuple.
            if (request.protocol == 1 && payload != nullptr && payload_size >= 8) {
                const int expected_echo_type = request.family == 4 ? 8 : 128;
                if (payload[0] != expected_echo_type || payload[1] != 0 ||
                    read16(payload + 6) != static_cast<std::uint16_t>(request.sequence)) return std::nullopt;
            }
            if (request.protocol == 2 && payload != nullptr && payload_size > 0) {
                std::array<std::uint8_t, 8> prefix{'M', 'T', 'R', '1', 0, 0, 0, 0};
                write32(prefix.data() + 4, static_cast<std::uint32_t>(request.sequence));
                // Some ICMP errors quote only the UDP header and expose no
                // application payload. Where bytes are present, use them to
                // reject delayed errors after an ephemeral source-port reuse.
                const auto count = std::min<std::size_t>(prefix.size(), payload_size);
                if (!std::equal(prefix.begin(), prefix.begin() + static_cast<std::ptrdiff_t>(count), payload)) return std::nullopt;
            }

            Result result;
            result.error_number = static_cast<int>(error.ee_errno);
            result.icmp_type = error.ee_type;
            result.icmp_code = error.ee_code;
            result.rtt_ms = elapsed;
            sockaddr_storage offender{};
            const std::size_t remaining = header.cmsg_len - header_size - sizeof(error);
            const std::size_t copied = std::min<std::size_t>(remaining, sizeof(offender));
            if (copied >= sizeof(sa_family_t)) {
                std::memcpy(&offender, error_bytes + sizeof(error), copied);
                result.address = numeric_address(reinterpret_cast<const sockaddr*>(&offender), copied);
            }
            const bool expired_hop = request.family == 4
                ? error.ee_type == 11 && error.ee_code == 0
                : error.ee_type == 3 && error.ee_code == 0;
            if (expired_hop) {
                result.status = Status::Hop;
                result.detail = result.address.empty()
                    ? "Time Exceeded received; router address unavailable"
                    : "Time Exceeded";
            } else {
                const bool port_unreachable = request.family == 4
                    ? error.ee_type == 3 && error.ee_code == 3
                    : error.ee_type == 1 && error.ee_code == 4;
                const bool from_target = same_address(reinterpret_cast<const sockaddr*>(&offender), copied,
                    reinterpret_cast<const sockaddr*>(&expected), socket_length(expected_size));
                if (port_unreachable && from_target && request.protocol == 2) {
                    result.status = Status::Destination;
                    result.detail = "Destination answered with UDP Port Unreachable";
                } else if (port_unreachable && from_target && request.protocol == 3) {
                    result.status = Status::Refused;
                    result.detail = "Destination answered with Port Unreachable; TCP refused";
                } else {
                    result.status = Status::Unreachable;
                    result.detail = "ICMP error (type " + std::to_string(error.ee_type) +
                        ", code " + std::to_string(error.ee_code) + "): " +
                        std::strerror(static_cast<int>(error.ee_errno));
                }
            }
            return result;
        }
        const std::size_t advance = CMSG_ALIGN(header.cmsg_len);
        if (advance < header.cmsg_len || advance > message.msg_controllen - offset) break;
        offset += advance;
    }
    return std::nullopt;
}

} // namespace detail

std::string Result::json() const {
    std::ostringstream text;
    text.imbue(std::locale::classic());
    text << "{\"status\":\"" << detail::status_name(status)
         << "\",\"address\":\"" << detail::json_escape(address.substr(0, INET6_ADDRSTRLEN))
         << "\",\"rttMs\":" << std::fixed << std::setprecision(3) << (std::isfinite(rtt_ms) ? rtt_ms : -1.0)
         << ",\"errno\":" << error_number << ",\"icmpType\":" << icmp_type
         << ",\"icmpCode\":" << icmp_code << ",\"retransmissions\":" << retransmissions
         << ",\"retransmissionsKnown\":" << (retransmissions_known ? "true" : "false")
         << ",\"detail\":\"" << detail::json_escape(detail.substr(0, kMaxDetail)) << "\"}";
    return text.str();
}

std::uint64_t create_session(std::uint64_t network_handle) {
    auto session = std::make_shared<Session>(network_handle);
    std::lock_guard<std::mutex> lock(sessions_mutex);
    if (sessions.size() >= 16) return 0;
    auto handle = next_handle.fetch_add(1);
    if (handle == 0) handle = next_handle.fetch_add(1);
    sessions.emplace(handle, std::move(session));
    return handle;
}

void cancel_session(std::uint64_t handle) {
    const auto session = find_session(handle);
    if (session) session->cancelled.store(true);
}

void destroy_session(std::uint64_t handle) {
    std::lock_guard<std::mutex> lock(sessions_mutex);
    const auto found = sessions.find(handle);
    if (found != sessions.end()) {
        found->second->cancelled.store(true);
        sessions.erase(found);
    }
}

Result probe(std::uint64_t handle, const Request& request) {
    const auto session = find_session(handle);
    if (!session) return simple(Status::LocalError, "Session is closed", EINVAL);
    if (session->cancelled.load()) return simple(Status::Cancelled, "Stopped by user");
    if (request.address.empty() || request.address.size() > INET6_ADDRSTRLEN ||
        request.scope_id < 0 || (request.family != 4 && request.family != 6) ||
        request.protocol < 1 || request.protocol > 3 || request.ttl < 1 || request.ttl > 255 ||
        request.timeout_ms < 500 || request.timeout_ms > 5000 ||
        (request.protocol != 1 && (request.port < 1 || request.port > 65535))) {
        return simple(Status::LocalError, "Invalid probe parameters", EINVAL);
    }
    ActiveProbe active(*session);
    if (!active.allowed()) return simple(Status::LocalError, "Too many simultaneous probes", EBUSY);

    sockaddr_storage target{};
    socklen_t target_size = 0;
    if (!parse_target(request, target, target_size)) return simple(Status::LocalError, "Invalid numeric target address", EINVAL);
    if (request.family == 6) {
        const auto* v6 = reinterpret_cast<const sockaddr_in6*>(&target);
        if (IN6_IS_ADDR_LINKLOCAL(&v6->sin6_addr) && request.scope_id == 0) {
            return simple(Status::LocalError, "IPv6 link-local targets require a scope/interface", EINVAL);
        }
    }

    const int family = request.family == 4 ? AF_INET : AF_INET6;
    const int transport = request.protocol == 1 ? (request.family == 4 ? static_cast<int>(IPPROTO_ICMP) : static_cast<int>(IPPROTO_ICMPV6))
                                               : (request.protocol == 2 ? IPPROTO_UDP : IPPROTO_TCP);
    // Stable UDP is serialized by the caller. Keep the connected socket
    // alive across probes so its source port remains reserved for this trace.
    std::unique_lock<std::mutex> guard(session->udp_mutex, std::defer_lock);
    if (request.stable_udp && (request.protocol != 2 || !guard.try_lock()))
        return simple(Status::LocalError, "Stable UDP probe already pending", EBUSY);
    const bool reuse = request.stable_udp && session->udp_fd >= 0;
    Socket socket(reuse ? ::fcntl(session->udp_fd, F_DUPFD_CLOEXEC, 0) : ::socket(family, (request.protocol == 3 ? SOCK_STREAM : SOCK_DGRAM) | SOCK_NONBLOCK | SOCK_CLOEXEC, transport));
    if (socket.get() < 0) return api_error("socket", errno);

#ifdef __ANDROID__
    if (!reuse && session->network_handle != 0 && ::android_setsocknetwork(
            static_cast<net_handle_t>(session->network_handle), socket.get()) != 0) {
        return api_error("bind network", errno);
    }
#else
    if (session->network_handle != 0) return simple(Status::Unsupported, "Android network handles are unavailable on this host", EOPNOTSUPP);
#endif

    const int enabled = 1;
    const int level = request.family == 4 ? IPPROTO_IP : IPPROTO_IPV6;
    const int receive_error = request.family == 4 ? IP_RECVERR : IPV6_RECVERR;
    const int hop_option = request.family == 4 ? IP_TTL : IPV6_UNICAST_HOPS;
    if (::setsockopt(socket.get(), level, receive_error, &enabled, sizeof(enabled)) < 0) return api_error("enable ICMP error reporting", errno);
    if (::setsockopt(socket.get(), level, hop_option, &request.ttl, sizeof(request.ttl)) < 0) return api_error("set hop limit", errno);
    if (!reuse && request.family == 6 && ::setsockopt(socket.get(), IPPROTO_IPV6, IPV6_V6ONLY, &enabled, sizeof(enabled)) < 0) {
        return api_error("set IPv6-only socket", errno);
    }

    if (reuse) {
        // Drain late packets and errors before advancing the TTL.
        std::array<char,2048> discard{};
        for (int i=0; i<32; ++i) {
            const auto err = ::recv(socket.get(),discard.data(),discard.size(),MSG_ERRQUEUE|MSG_DONTWAIT);
            const auto dat = ::recv(socket.get(),discard.data(),discard.size(),MSG_DONTWAIT);
            if (err < 0 && dat < 0) break;
        }
    }
    const auto payload = make_payload(*session, request);
#ifdef SO_TIMESTAMPNS
    const int timestamp_enabled = 1;
    if (!reuse) (void)::setsockopt(socket.get(), SOL_SOCKET, SO_TIMESTAMPNS,
                                  &timestamp_enabled, sizeof(timestamp_enabled));
#endif
    if (session->cancelled.load()) return simple(Status::Cancelled, "Stopped by user");

    auto finish = [&](Result result) {
        if (request.protocol == 3) add_tcp_info(socket.get(), result);
        return result;
    };
    ProbeStart started;
    const int connected = reuse ? 0 : ::connect(socket.get(), reinterpret_cast<const sockaddr*>(&target), target_size);
    if (connected != 0 && errno != EINPROGRESS && errno != EWOULDBLOCK && errno != EALREADY) {
        const int connect_error = errno;
        if (auto result = read_error(socket.get(), request, started)) return finish(*result);
        if (request.protocol == 3 && connect_error == ECONNREFUSED) {
            auto result = simple(Status::Refused, "TCP connection refused (host or firewall responded)", connect_error);
            result.address = request.address;
            result.rtt_ms = elapsed_ms(started);
            return finish(result);
        }
        return finish(api_error("connect", connect_error));
    }
    if (request.stable_udp && !reuse) {
        session->udp_fd = ::fcntl(socket.get(), F_DUPFD_CLOEXEC, 0);
        if (session->udp_fd < 0) return api_error("reserve UDP flow", errno);
    }
    if (request.protocol == 3 && connected == 0) {
        auto result = simple(Status::Destination, "TCP connection accepted");
        result.address = request.address;
        result.rtt_ms = elapsed_ms(started);
        return finish(result);
    }

    if (request.protocol != 3) {
        std::array<std::uint8_t, 32> packet{};
        const std::uint8_t* bytes = payload.data();
        std::size_t size = payload.size();
        if (request.protocol == 1) {
            packet[0] = static_cast<std::uint8_t>(request.family == 4 ? 8 : 128);
            write16(packet.data() + 6, static_cast<std::uint16_t>(request.sequence));
            std::copy(payload.begin(), payload.end(), packet.begin() + 8);
            if (request.family == 4) write16(packet.data() + 2, checksum(packet.data(), packet.size()));
            bytes = packet.data();
            size = packet.size();
        }
        ssize_t sent;
        do { started = ProbeStart{}; sent = ::send(socket.get(), bytes, size, MSG_NOSIGNAL); } while (sent < 0 && errno == EINTR && !session->cancelled.load());
        if (sent != static_cast<ssize_t>(size)) {
            const int send_error = sent < 0 ? errno : EIO;
            if (auto result = read_error(socket.get(), request, started)) return finish(*result);
            return finish(api_error("send", send_error));
        }
    }

    const auto deadline = started.mono + std::chrono::milliseconds(request.timeout_ms);
    while (!session->cancelled.load()) {
        // Drain error queue before SO_ERROR; SO_ERROR alone cannot identify a
        // router, and older kernels may provide only this weaker information.
        if (auto result = read_error(socket.get(), request, started)) return finish(*result);
        const auto now = Clock::now();
        if (now >= deadline) break;
        const auto left = std::chrono::duration_cast<std::chrono::milliseconds>(deadline - now).count();
        const int wait_ms = static_cast<int>(std::max<std::int64_t>(1, std::min<std::int64_t>(left, kPollSliceMs)));
        pollfd descriptor{};
        descriptor.fd = socket.get();
        descriptor.events = static_cast<short>(POLLIN | POLLERR | (request.protocol == 3 ? POLLOUT : 0));
        const int ready = ::poll(&descriptor, 1, wait_ms);
        if (ready < 0) {
            if (errno == EINTR) continue;
            return finish(api_error("poll", errno));
        }
        if (ready == 0) continue;
        if (descriptor.revents & POLLNVAL) return finish(simple(Status::LocalError, "Probe socket became invalid", EBADF));
        if (auto result = read_error(socket.get(), request, started)) return finish(*result);

        if (request.protocol == 3 && (descriptor.revents & (POLLOUT | POLLERR | POLLHUP))) {
            int socket_error = 0;
            socklen_t size = sizeof(socket_error);
            if (::getsockopt(socket.get(), SOL_SOCKET, SO_ERROR, &socket_error, &size) < 0) return finish(api_error("read TCP result", errno));
            if (socket_error == 0 && (descriptor.revents & POLLOUT)) {
                // SO_ERROR is read-and-clear: verify a peer exists before
                // interpreting zero as a successful connection.
                sockaddr_storage peer{};
                socklen_t peer_size = sizeof(peer);
                if (::getpeername(socket.get(), reinterpret_cast<sockaddr*>(&peer), &peer_size) == 0) {
                    auto result = simple(Status::Destination, "TCP connection accepted; duration is connect time");
                    result.address = request.address;
                    result.rtt_ms = elapsed_ms(started);
                    return finish(result);
                }
            } else if (socket_error == ECONNREFUSED) {
                auto result = simple(Status::Refused, "TCP connection refused (host or firewall responded)", socket_error);
                result.address = request.address;
                result.rtt_ms = elapsed_ms(started);
                return finish(result);
            } else if (socket_error == ETIMEDOUT) {
                return finish(simple(Status::Timeout, "TCP connect attempt timed out", socket_error));
            } else if (socket_error != 0) {
                auto result = simple(Status::LocalError,
                    "TCP error without router metadata; hop support is unconfirmed: " + std::string(std::strerror(socket_error)), socket_error);
                result.rtt_ms = elapsed_ms(started);
                return finish(result);
            }
            // A HUP with no peer and no retrievable error has no safe router
            // attribution. Do not busy-loop or invent a destination response.
            if (descriptor.revents & POLLHUP) {
                return finish(simple(Status::LocalError, "TCP attempt ended without attributable router metadata", EPROTO));
            }
        }

        if (request.protocol != 3 && (descriptor.revents & POLLIN)) {
            std::array<std::uint8_t, 2048> reply{};
            sockaddr_storage sender{};
            alignas(cmsghdr) std::array<std::uint8_t, 512> control{};
            iovec iov{reply.data(), reply.size()};
            msghdr message{};
            message.msg_name = &sender;
            message.msg_namelen = sizeof(sender);
            message.msg_iov = &iov;
            message.msg_iovlen = 1;
            message.msg_control = control.data();
            message.msg_controllen = control.size();
            const auto received = ::recvmsg(socket.get(), &message, MSG_DONTWAIT);
            const auto sender_size = message.msg_namelen;
            if (received >= 0) {
                if (!same_address(reinterpret_cast<const sockaddr*>(&sender), socket_length(sender_size),
                                  reinterpret_cast<const sockaddr*>(&target), socket_length(target_size))) continue;
                if (request.protocol == 1) {
                    const int echo_reply = request.family == 4 ? 0 : 129;
                    if (received < 32 || reply[0] != echo_reply || reply[1] != 0 ||
                        read16(reply.data() + 6) != static_cast<std::uint16_t>(request.sequence) ||
                        !std::equal(payload.begin(), payload.end(), reply.begin() + 8)) continue;
                }
                auto result = simple(Status::Destination, request.protocol == 1 ? "Echo Reply" : "UDP response received");
                result.address = numeric_address(reinterpret_cast<const sockaddr*>(&sender), socket_length(sender_size));
                result.rtt_ms = receive_ms(started, message);
                return finish(result);
            }
            if (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR) {
                const int receive_error_number = errno;
                if (auto result = read_error(socket.get(), request, started)) return finish(*result);
                return finish(api_error("receive", receive_error_number));
            }
        }
        if (request.protocol != 3 && (descriptor.revents & POLLERR)) {
            int socket_error = 0;
            socklen_t size = sizeof(socket_error);
            if (::getsockopt(socket.get(), SOL_SOCKET, SO_ERROR, &socket_error, &size) == 0 && socket_error != 0) {
                auto result = simple(Status::LocalError,
                    "Socket error without ICMP router metadata: " + std::string(std::strerror(socket_error)), socket_error);
                result.rtt_ms = elapsed_ms(started);
                return finish(result);
            }
        }
    }
    if (session->cancelled.load()) return finish(simple(Status::Cancelled, "Stopped by user"));
    return finish(simple(Status::Timeout, request.protocol == 3
        ? "No response before TCP connect-attempt timeout; network filtering or hop support may be unknown"
        : "No response before timeout"));
}

} // namespace mtr
