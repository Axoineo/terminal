cmake_minimum_required(VERSION 3.22.1)
project(terminal_local C)

add_library(terminal_local SHARED local/termux_pty.c)
target_compile_options(terminal_local PRIVATE -Wall -Wextra -Werror -fstack-protector-strong)
target_link_options(terminal_local PRIVATE
    "-Wl,-z,max-page-size=16384" "-Wl,-z,relro" "-Wl,-z,now" "-Wl,-z,noexecstack")
