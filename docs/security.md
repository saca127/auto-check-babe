# Chính Sách Bảo Mật & Quyền Riêng Tư (Security & Privacy)

Dự án Baby Monitor được thiết kế theo nguyên tắc **Privacy by Design**, đảm bảo video và âm thanh trong phòng ngủ của em bé được bảo vệ tuyệt đối.

---

## 1. Mã Hóa Luồng Truyền Thông (End-to-End Media Encryption)
- **WebRTC DTLS-SRTP:** Toàn bộ dữ liệu video và microphone được mã hóa bằng giao thức DTLS (Datagram Transport Layer Security) và SRTP (Secure Real-time Transport Protocol).
- **Direct Peer-to-Peer:** Khi hai máy ở cùng mạng Wi-Fi hoặc có thể kết nối trực tiếp, dữ liệu media truyền thẳng giữa 2 máy, không đi qua bất kỳ server trung gian nào.
- **Không Lưu Trữ Media:** Máy chủ Signaling và TURN Server không ghi nhận, không ghi hình và không lưu trữ bất kỳ frame video hay âm thanh nào của người dùng.

---

## 2. Xác Thực Ghép Nối (Secure Pairing)
- **Mã PIN 6 số có thời hạn (5-Minute TTL):** Tránh việc quét ngẫu nhiên hoặc brute-force mã ghép nối.
- **Mã Token Xác Thực (32-byte cryptographic token):** Mã QR nhúng token bảo mật chỉ chia sẻ khi quét trực tiếp từ màn hình thiết bị Camera.
- **Xác Nhận Người Dùng Chủ Động (Explicit Confirmation):** Camera Device hiển thị hộp thoại xác nhận khi có Parent Device cố gắng kết nối.
- **Chống Trùng Lặp Thiết Bị:** Máy chủ tự động từ chối kết nối thứ 2 nếu Camera đã có Parent đang giám sát.

---

## 3. Bảo Mật Thiết Bị Cục Bộ (Local Device Security)
- **Android Keystore & EncryptedSharedPreferences:** Mọi thông tin cấu hình, deviceId và pairedToken đều được mã hóa bằng khóa bảo mật phần cứng AES-256 GCM do Android Keystore bảo vệ.
- **Sanitization Log:** Tuyệt đối không ghi thông tin token, SDP credential hay dữ liệu media vào Android Logcat.
