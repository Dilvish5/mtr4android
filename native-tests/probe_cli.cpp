// SPDX-License-Identifier: MIT
// Copyright (c) 2026 MTR - Multi Trace Route contributors.
#include "probe_engine.h"
#include <exception>
#include <iostream>

int main(int argc, char** argv) {
    if (argc != 7) {
        std::cerr << "Usage: mtr-probe <4|6> <icmp|udp|tcp> <numeric-ip> <port> <ttl> <timeout-ms>\n";
        return 2;
    }
    try {
        mtr::Request request;
        request.family = std::stoi(argv[1]);
        const std::string protocol = argv[2];
        request.protocol = protocol == "icmp" ? 1 : protocol == "udp" ? 2 : protocol == "tcp" ? 3 : 0;
        request.address = argv[3];
        request.port = std::stoi(argv[4]);
        request.ttl = std::stoi(argv[5]);
        request.timeout_ms = std::stoi(argv[6]);
        request.sequence = 1;
        const auto handle = mtr::create_session(0);
        const auto result = mtr::probe(handle, request);
        mtr::destroy_session(handle);
        std::cout << result.json() << '\n';
        return result.status == mtr::Status::LocalError || result.status == mtr::Status::Unsupported ? 1 : 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 2;
    }
}
