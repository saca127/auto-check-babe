# Kế Hoạch & Hướng Dẫn Kiểm Thử (QA & Test Guide)

Tài liệu này hướng dẫn chi tiết các bước kiểm thử hệ thống Baby Monitor.

---

## 1. Kiểm Thử Tự Động (Automated Tests)

### 1.1. Backend Signaling Server Unit Tests
Chạy lệnh kiểm thử PairingManager và logic tạo mã PIN/Session:
```bash
cd server
npm test
```
**Các ca kiểm thử bao gồm:**
- Khởi tạo session với mã 6 chữ số ngẫu nhiên.
- Tìm kiếm session qua mã PIN (hỗ trợ xóa khoảng trắng `482 913`).
- Tự động làm mới mã PIN và gia hạn thời gian 5 phút.
- Từ chối mã PIN không tồn tại hoặc hết hạn.

---

## 2. Kiểm Thử Thủ Công (Manual Test Cases)

| Mã Ca | Kịch Bản | Kết Quả Mong Đợi |
| :--- | :--- | :--- |
| **TC-01** | Chọn vai trò Camera trên Máy A | App xin quyền Camera/Mic -> hiển thị mã QR + mã PIN 6 số với đồng hồ 5:00 đếm ngược. |
| **TC-02** | Quét QR từ Máy B (Parent) | Máy A hiện popup `"Allow connection from Parent Phone?"` -> Bấm Allow -> Máy B nhận được video/audio trực tiếp. |
| **TC-03** | Nhập mã PIN 6 số trên Máy B | Kết nối thành công tương tự quét QR. |
| **TC-04** | Kiểm tra độ trễ (Latency) | Độ trễ hình ảnh và âm thanh < 500ms khi ở cùng Wi-Fi. |
| **TC-05** | Khóa màn hình Máy A (Camera) | Màn hình Máy A tắt nhưng Máy B vẫn nhận video & âm thanh liên tục không bị gián đoạn. |
| **TC-06** | Bật chế độ Dim tiết kiệm pin trên Máy A | Màn hình Máy A chuyển đen tuyền, chạm vào màn hình sáng lại. Máy B vẫn xem bình thường. |
| **TC-07** | Đổi camera từ xa (Flip Camera) | Bấm nút Flip trên Máy B -> Camera trên Máy A tự động chuyển từ Camera sau sang trước và ngược lại. |
| **TC-08** | Mute Audio trên Máy B | Máy B ngắt tiếng cục bộ. Bấm Unmute phát lại bình thường. |
| **TC-09** | Tắt bật Wi-Fi (Network Switch) | App chuyển sang trạng thái `"Reconnecting..."` và tự động khôi phục luồng video trong 2–5 giây. |
| **TC-10** | Xem Chẩn đoán (Diagnostics) | Bấm icon Speedometer trên Máy B -> hiển thị RTT (ms), Packet Loss (%), FPS, Codec và nút sao chép. |
