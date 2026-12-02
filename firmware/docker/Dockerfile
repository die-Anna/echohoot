# Build-Umgebung für die Pico-2-Firmware (nur zum Prüfen; Bauen geht auch mit der VS-Code-Erweiterung)
FROM debian:bookworm-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
        cmake ninja-build gcc-arm-none-eabi libnewlib-arm-none-eabi libstdc++-arm-none-eabi-newlib \
        build-essential git ca-certificates python3 libusb-1.0-0-dev pkg-config \
    && rm -rf /var/lib/apt/lists/*
RUN git clone --depth 1 --branch 2.2.0 https://github.com/raspberrypi/pico-sdk.git /opt/pico-sdk \
    && cd /opt/pico-sdk && git submodule update --init --depth 1 lib/tinyusb
RUN git clone --depth 1 --branch 2.2.0 https://github.com/raspberrypi/picotool.git /tmp/picotool \
    && cmake -S /tmp/picotool -B /tmp/picotool/build -G Ninja -DPICO_SDK_PATH=/opt/pico-sdk -DCMAKE_INSTALL_PREFIX=/opt/picotool \
    && cmake --build /tmp/picotool/build && cmake --install /tmp/picotool/build && rm -rf /tmp/picotool
ENV PICO_SDK_PATH=/opt/pico-sdk
ENV picotool_DIR=/opt/picotool/lib/cmake/picotool
WORKDIR /src
