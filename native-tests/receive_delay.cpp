// SPDX-License-Identifier: MIT
#include "probe_engine.h"
#include <arpa/inet.h>
#include <unistd.h>
#include <iostream>
#include <chrono>
#include <thread>
#include <future>
#include <cerrno>

extern "C" ssize_t __real_recvmsg(int, msghdr*, int);
extern "C" ssize_t __wrap_recvmsg(int fd, msghdr* msg, int flags) {
    auto n = __real_recvmsg(fd, msg, flags);
    if (n >= 0 && (flags & MSG_DONTWAIT)) std::this_thread::sleep_for(std::chrono::milliseconds(30));
    return n;
}
extern "C" ssize_t __real_recvfrom(int, void*, size_t, int, sockaddr*, socklen_t*);
extern "C" ssize_t __wrap_recvfrom(int fd, void* data, size_t size, int flags, sockaddr* addr, socklen_t* len) {
    auto n = __real_recvfrom(fd,data,size,flags,addr,len);
    if (n >= 0 && (flags & MSG_DONTWAIT)) std::this_thread::sleep_for(std::chrono::milliseconds(30));
    return n;
}
int main() {
    int failures = 0;
    auto session = mtr::create_session(0);
    for (bool closed : {false,true}) {
        int fd = socket(AF_INET, SOCK_DGRAM, 0);
        sockaddr_in a{};
        a.sin_family=AF_INET;
        a.sin_addr.s_addr=htonl(INADDR_LOOPBACK);
        socklen_t len=sizeof(a);
        if(fd<0 || bind(fd,reinterpret_cast<sockaddr*>(&a),len) ||
            getsockname(fd,reinterpret_cast<sockaddr*>(&a),&len)) return 1;
        timeval timeout{2,0};
        setsockopt(fd,SOL_SOCKET,SO_RCVTIMEO,&timeout,sizeof(timeout));
        std::future<void> echo;
        if(closed) close(fd);
        else echo = std::async(std::launch::async,[fd] {
            char bytes[256];
            sockaddr_in peer{};
            socklen_t size=sizeof(peer);
            auto count=recvfrom(fd,bytes,sizeof(bytes),0,reinterpret_cast<sockaddr*>(&peer),&size);
            if(count>0)sendto(fd,bytes,static_cast<size_t>(count),0,reinterpret_cast<sockaddr*>(&peer),size);
            close(fd);
        });
        mtr::Request r;
        r.address="127.0.0.1";r.protocol=2;r.port=ntohs(a.sin_port);
        auto start=std::chrono::steady_clock::now();
        auto result=mtr::probe(session,r);
        double total=std::chrono::duration<double,std::milli>(std::chrono::steady_clock::now()-start).count();
        std::cout<<(closed?"ICMP error queue":"UDP echo")<<" total "<<total<<" ms, measured "<<result.rtt_ms<<" ms\n";
        if (result.status!=mtr::Status::Destination || result.rtt_ms<0 || total-result.rtt_ms<25) ++failures;
    }
    mtr::destroy_session(session);
    return failures;
}
