# README.md

# The Backroom: High-Performance Synchronized Audio Engine

**The Backroom** is a professional-grade Android framework for low-latency, real-time audio streaming and collaborative vocal processing. It bypasses the standard Android Java audio stack by utilizing the **Oboe C++ library** and **Precision Time Protocol (PTP)** to eliminate the "echo effect" across multiple devices on a local network.

---

## 🚀 Core Features

* **Zero-Latency Audio:** Built on **AAudio** and **OpenSL ES** via the Google Oboe C++ engine.
* **Precision Clock Sync:** Implements a custom **PTP (Precision Time Protocol)** handshake to calculate Round Trip Time (RTT) and align guest playback within microseconds of the host.
* **Real-Time C++ FX:** Instantaneous **Pitch Shifting (Auto-Tune)** and **Feedback Delay (Reverb)** processed at the NDK level.
* **High-Speed WebSockets:** Uses the **Ktor** asynchronous engine for raw PCM data transmission.
* **Automatic Discovery:** Uses **NSD (Network Service Discovery)** to allow guests to find the host instantly.

---

## 🛠 Technical Stack

| Component | Technology |
| :--- | :--- |
| **Language** | Kotlin / C++17 |
| **Audio Engine** | Google Oboe (NDK) |
| **Networking** | Ktor WebSockets / Netty |
| **Discovery** | mDNS / NSD (Network Service Discovery) |
| **Build System** | Gradle Kotlin DSL (.kts) / CMake |

---

## 📦 Project Structure

* `/app/src/main/cpp/native-lib.cpp`: High-speed DSP logic for pitch shifting and low-latency audio callbacks.
* `/app/src/main/java/com/sean/thebackroom/BackroomManager.kt`: Master Clock PTP logic and WebSocket server/client management.
* `/app/src/main/java/com/sean/thebackroom/MainActivity.kt`: UI ViewBinding and hardware microphone capture.
* `/app/build.gradle.kts`: Module configuration for NDK and Ktor dependencies.

---

## 🛠 Setup & Installation

1. **Prerequisites:** Install **NDK (Side by side)** and **CMake 3.22.1+** via Android Studio SDK Manager.
2. **Clone:** `git clone https://github.com/sean/the-backroom.git`
3. **Sync:** Open in Android Studio and click **Sync Project with Gradle Files**.
4. **Permissions:** Ensure `RECORD_AUDIO` and `INTERNET` permissions are granted on the physical device.

---

## 🎮 How to Use

1. Connect two or more Android devices to the **same Wi-Fi network**.
2. On the **Master Device**, tap **HOST BACKROOM**.
3. On the **Guest Devices**, tap **JOIN BACKROOM**.
4. Adjust the **Pitch** and **Reverb** sliders; the Master Clock will automatically compensate for network jitter to keep all devices in phase.

---

## ⚖ License
Proprietary / Serious Endeavor
