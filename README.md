# Baby Monitor – Two-Phone Camera Monitoring System

Ứng dụng giám sát em bé bằng 2 điện thoại Android thông minh: một điện thoại đóng vai trò **Camera** đặt trong phòng em bé, một điện thoại đóng vai trò **Parent Monitor** cho cha mẹ theo dõi.

---

## 🌟 Điểm Nổi Bật

- **Độ trễ thời gian thực cực thấp (< 500ms):** Sử dụng WebRTC với bộ giải mã video VP8/H.264 và âm thanh Opus.
- **Ghép nối an toàn tiện lợi:** Quét mã QR bảo mật hoặc nhập mã PIN 6 chữ số có hiệu lực 5 phút.
- **Duy trì stream khi khóa màn hình:** Chạy Android Foreground Service với `WakeLock` chuyên dụng, cho phép stream liên tục cả khi tắt màn hình hoặc chuyển ứng dụng nền.
- **Chế độ tiết kiệm pin (Screen Dimming):** Hạ độ sáng màn hình camera về mức tối thiểu để không làm chói mắt bé và tiết kiệm pin tối đa.
- **Điều khiển từ xa:** Cho phép cha mẹ đổi camera trước/sau, bật đèn flash, tắt tiếng từ xa.
- **Tự động khôi phục kết nối (Auto-reconnection):** Thuật toán Exponential Backoff và ICE Restart tự phục hồi khi chuyển mạng Wi-Fi/4G.
- **Bảo mật tuyệt đối (Privacy by Design):** Mã hóa đầu cuối DTLS-SRTP, không ghi âm/lưu trữ video lên đám mây.

---

## 📁 Cấu Trúc Dự Án

```
auto-check-babe/
├── android/                             # Android App (Kotlin + Jetpack Compose)
│   ├── app/src/main/
│   │   ├── java/com/babymonitor/
│   │   │   ├── core/                    # WebRTC, Signaling, Network, Security Keystore
│   │   │   ├── feature/
│   │   │   │   ├── onboarding/          # Chọn vai trò Camera / Parent
│   │   │   │   ├── pairing/             # Sinh QR, quét QR, nhập PIN
│   │   │   │   ├── camera/              # Camera Foreground Service & UI
│   │   │   │   ├── parent/              # Parent Video Viewer toàn màn hình
│   │   │   │   ├── diagnostics/         # Xem thông số RTT, FPS, Bitrate
│   │   │   │   └── settings/            # Cài đặt server URL, chất lượng video
│   │   │   └── MainActivity.kt
│   │   └── AndroidManifest.xml
│   └── build.gradle.kts
│
├── server/                              # Signaling Server (Node.js TypeScript + WebSocket)
│   ├── src/
│   │   ├── pairing/                     # Quản lý phiên ghép nối (TTL 5 phút)
│   │   ├── signaling/                   # Điều phối WebRTC SDP & ICE
│   │   └── server.ts
│   └── package.json
│
├── infrastructure/                      # Triển khai Docker & CoTURN
│   ├── docker-compose.yml
│   └── turnserver.conf
│
├── docs/                                # Tài liệu kỹ thuật
│   ├── architecture.md
│   ├── api.md
│   ├── security.md
│   └── testing.md
│
└── Baby_Monitor_Project_Specification.md # Tài liệu đặc tả kỹ thuật gốc
```

---

## 🚀 Hướng Dẫn Khởi Chạy

### 1. Khởi động Backend Signaling Server

#### Cách A: Chạy trực tiếp với Node.js
```bash
cd server
npm install
npm run build
npm start
```
Server sẽ lắng nghe tại `http://localhost:8080` và WebSocket `ws://localhost:8080/ws`.

#### Cách B: Chạy qua Docker Compose (Kèm CoTURN STUN/TURN)
```bash
cd infrastructure
docker-compose up -d
```

---

### 2. Cài Đặt & Chạy Ứng Dụng Android
1. Mở thư mục `android/` bằng **Android Studio**.
2. Kết nối 2 thiết bị Android (hoặc 1 máy thật + 1 máy ảo).
3. Biên dịch và cài đặt ứng dụng lên cả 2 thiết bị:
   - **Máy 1:** Chọn `Use as Baby Camera`.
   - **Máy 2:** Chọn `Use as Parent Monitor` -> Quét mã QR hiển thị trên Máy 1.
4. Bắt đầu theo dõi em bé thời gian thực!

---

## 🧪 Kiểm Thử
Chạy bộ kiểm thử tự động cho Server:
```bash
cd server
npm test
```
Chi tiết kịch bản kiểm thử xem tại [docs/testing.md](docs/testing.md).
