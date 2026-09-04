# Kiến Trúc Hệ Thống Baby Monitor (System Architecture)

Hệ thống **Baby Monitor** được thiết kế biến 2 điện thoại Android thông minh thành giải pháp camera giám sát em bé độ trễ cực thấp (< 500ms), bảo mật cao và tiết kiệm năng lượng.

---

## 1. Thành Phần Tổng Quan

```
                                +---------------------------+
                                |  Signaling Server (WS)    |
                                |  (Session & SDP Exchange) |
                                +-------------+-------------+
                                              |
                   +--------------------------+--------------------------+
                   | (Signaling: SDP/ICE)                                | (Signaling: SDP/ICE)
                   v                                                     v
       +-----------------------+                             +-----------------------+
       |     Camera Device     |                             |     Parent Device     |
       |  (Placed in Nursery)  | <========= WebRTC ========> |   (Carried by Parent) |
       | - CameraX Video Track |       (Video + Audio)       | - Fullscreen Renderer |
       | - Opus Audio Track    |     Direct P2P / TURN       | - Audio Focus Manager |
       | - Foreground Service  |                             | - Remote Camera Ctrl  |
       +-----------------------+                             +-----------------------+
```

---

## 2. Luồng Hoạt Động (Flow Sequence)

### 2.1. Thiết Lập & Ghép Nối (Pairing Flow)
1. **Camera Mode** mở app -> Gửi HTTP `POST /api/v1/pairing/create` tới Signaling Server.
2. Server tạo `sessionId`, cấp mã PIN 6 số (ví dụ: `482 913`) và Auth Token, TTL 5 phút.
3. Camera hiển thị mã QR và mã PIN 6 số trên màn hình.
4. **Parent Mode** mở app -> Quét mã QR (hoặc nhập 6 số thủ công) -> Gửi yêu cầu `JOIN_PARENT` qua WebSocket tới server.
5. Camera nhận được thông báo yêu cầu ghép nối và hiển thị dialog: `Allow / Reject`.
6. Camera bấm `Allow` -> Server xác thực thành công và thông báo cho cả 2 máy kết nối WebRTC.

### 2.2. Thiết Lập Luồng WebRTC (Media Flow)
```mermaid
sequenceDiagram
    autonumber
    actor C as Camera Device
    participant S as Signaling Server
    actor P as Parent Device

    C->>S: REGISTER_CAMERA (sessionId)
    P->>S: JOIN_PARENT (sessionId, token)
    S->>C: JOIN_PARENT (Parent connected)
    Note over C: Khởi tạo Video & Audio Track
    C->>S: OFFER (SDP)
    S->>P: OFFER (SDP)
    Note over P: Thiết lập Remote SDP & Tạo Answer
    P->>S: ANSWER (SDP)
    S->>C: ANSWER (SDP)
    C->>S: ICE_CANDIDATE
    S->>P: ICE_CANDIDATE
    P->>S: ICE_CANDIDATE
    S->>C: ICE_CANDIDATE
    Note over C,P: WebRTC P2P Connected (Video + Audio)
```

---

## 3. Hoạt Động Chạy Nền & Khóa Màn Hình (Background & Screen Lock)

### 3.1. Thách thức trên Android OS
Trên Android 9 (Pie) đến Android 14+, hệ điều hành áp dụng chính sách ngắt quyền truy cập Camera/Microphone khi ứng dụng vào Background hoặc màn hình bị khóa.

### 3.2. Giải pháp kỹ thuật
1. **Foreground Service:** Sử dụng `CameraMonitoringService` gắn kèm Notification cố định (`ONGOING`) mức ưu tiên cao (`IMPORTANCE_HIGH`).
2. **Foreground Service Types (Android 14+):** Khai báo tường minh `foregroundServiceType="camera|microphone"`.
3. **Partial WakeLock:** Giữ CPU không rơi vào trạng thái Deep Sleep (`PowerManager.PARTIAL_WAKE_LOCK`).
4. **Chế độ Dim Màn Hình Tiết Kiệm Pin:** Cho phép phụ huynh chạm nút Bedtime trên Camera Device để đưa độ sáng màn hình về 0.01 và hiển thị nền đen tuyền (tiết kiệm pin tối đa trên màn hình AMOLED) trong khi camera và WebRTC vẫn stream 100% công suất.

---

## 4. Tự Động Phục Hồi Kết Nối (Auto-Reconnection)

Hệ thống tích hợp `ReconnectionManager` và `NetworkMonitor`:
- Khi mất sóng Wi-Fi hoặc chuyển sang 4G/5G, `NetworkMonitor` phát hiện sự kiện và kích hoạt quy trình **ICE Restart**.
- Nếu WebSocket signaling bị ngắt, client thực hiện kết nối lại theo chiến lược **Exponential Backoff**:
  $$1s \rightarrow 2s \rightarrow 4s \rightarrow 8s \rightarrow 16s \rightarrow 30s \rightarrow 60s$$
