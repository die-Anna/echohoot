cmake_minimum_required(VERSION 3.13)

set(PICO_BOARD pico2 CACHE STRING "Board")
include(pico_sdk_import.cmake)

# Stapel von Kern 1: 4 KiB statt 2 KiB (Voreinstellung); vor pico_sdk_init, damit pico_multicore es sieht
add_compile_definitions(PICO_CORE1_STACK_SIZE=0x1000)

project(fledermaus C CXX ASM)
set(CMAKE_C_STANDARD 11)
pico_sdk_init()

# Filter Stufe 2 (dsp.c): Vorgabe AUS = 96 Abgriffe wie bisher. EIN = Halbband mit 97 Abgriffen
# (jeder zweite Koeffizient ist null und entfällt, etwa halb so viele Befehle in Stufe 2).
# Erst einschalten, wenn die am Gerät gemessene Last über 85 % liegt (README, Abschnitt Filter):
#   cmake -S . -B build-docker-hb -G Ninja -DFM_HALBBAND=ON
option(FM_HALBBAND "Filter Stufe 2 als Halbband (97 Abgriffe) statt 96 Abgriffe" OFF)

# Zwei Bauten aus denselben Quellen; sie unterscheiden sich nur in der Größe des
# Transferpuffers des USB-Vendor-Treibers (tusb_config.h, FM_VENDOR_EPSIZE):
#   fledermaus_ep512  Hauptfassung: ein Transfer = ein ganzer Block, die 8 Pakete setzt der Treiber im Interrupt fort
#   fledermaus_ep64   Reserve: ein Transfer = ein Paket (Verhalten von TinyUSB ohne Angabe)
# Der Endpunkt-Deskriptor (wMaxPacketSize 64) ist in beiden gleich.
function(fledermaus_bau name epsize)
    add_executable(${name} main.c dsp.c usb_descriptors.c)
    pico_generate_pio_header(${name} ${CMAKE_CURRENT_LIST_DIR}/pdm.pio)
    target_include_directories(${name} PRIVATE ${CMAKE_CURRENT_LIST_DIR})
    target_compile_definitions(${name} PRIVATE FM_VENDOR_EPSIZE=${epsize})
    target_compile_options(${name} PRIVATE -O2 -Wall)
    if(FM_HALBBAND)
        target_compile_definitions(${name} PRIVATE FM_HALBBAND=1)
    endif()
    target_link_libraries(${name} PRIVATE
        pico_stdlib pico_multicore pico_unique_id
        hardware_pio hardware_dma hardware_clocks hardware_vreg
        tinyusb_device)

    # eigenes USB-Gerät, Meldungen nur über UART (GP0/GP1)
    pico_enable_stdio_usb(${name} 0)
    pico_enable_stdio_uart(${name} 1)
    pico_add_extra_outputs(${name})
endfunction()

fledermaus_bau(fledermaus_ep512 512)
fledermaus_bau(fledermaus_ep64 64)
