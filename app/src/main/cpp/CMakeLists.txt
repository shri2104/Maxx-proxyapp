cmake_minimum_required(VERSION 3.4.1)

add_library(
        tun2socks-lib
        SHARED
        Tun2SocksBridge.cpp
)

include_directories(
        src/main/cpp/include
)

target_link_libraries(
        tun2socks-lib
        log
)
