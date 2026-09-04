# Tài Liệu API & Giao Thức WebSocket (Signaling Protocol)

Hệ thống giao tiếp qua 2 kênh:
1. **HTTP REST API**: Cung cấp thông tin cấu hình, tạo phiên ghép nối, xác thực mã PIN.
2. **WebSocket Signaling API**: Trao đổi thời gian thực các bản tin SDP, ICE Candidates, Telemetry và Remote Control.

---

## 1. HTTP REST Endpoints

### 1.1. Health Check
`GET /health`
- **Response**:
```json
{
  "status": "ok",
  "timestamp": 1714800000000,
  "uptime": 124.5
}
```

### 1.2. Tạo Phiên Ghép Nối (Create Pairing Session)
`POST /api/v1/pairing/create`
- **Request Body**:
```json
{
  "cameraId": "DEV-A8F29",
  "cameraName": "Phòng Em Bé",
  "serverUrl": "http://192.168.1.100:8080"
}
```
- **Response**:
```json
{
  "sessionId": "SESSION-4E2A89C1",
  "pairingCode": "482913",
  "expiresAt": 1714800300000,
  "authToken": "a4f8...32bytes",
  "qrPayload": {
    "version": 1,
    "sessionId": "SESSION-4E2A89C1",
    "pairingCode": "482913",
    "cameraId": "DEV-A8F29",
    "serverUrl": "http://192.168.1.100:8080",
    "token": "a4f8...32bytes",
    "expiresAt": 1714800300000
  }
}
```

### 1.3. Xác Thực Mã PIN Thủ Công
`POST /api/v1/pairing/verify`
- **Request Body**:
```json
{
  "pairingCode": "482913"
}
```
- **Response (200 OK)**:
```json
{
  "sessionId": "SESSION-4E2A89C1",
  "cameraId": "DEV-A8F29",
  "cameraName": "Phòng Em Bé",
  "expiresAt": 1714800300000
}
```

---

## 2. WebSocket Signaling Protocol (`ws://{host}:{port}/ws`)

Cấu trúc bản tin cơ bản:
```json
{
  "type": "MESSAGE_TYPE",
  "sessionId": "SESSION-4E2A89C1",
  "senderRole": "CAMERA | PARENT | SERVER",
  "senderId": "DEV-A8F29",
  "payload": "{...}",
  "timestamp": 1714800005000
}
```

### Các Loại Bản Tin:
| Message Type | Người Gửi | Mô Tả |
| :--- | :--- | :--- |
| `REGISTER_CAMERA` | Camera | Đăng ký socket Camera với `sessionId` |
| `JOIN_PARENT` | Parent | Yêu cầu tham gia phiên của Camera |
| `PAIRING_CONFIRMATION_REQUEST` | Server -> Camera | Hỏi người dùng Camera có đồng ý cho Parent kết nối |
| `PAIRING_CONFIRMATION_RESPONSE` | Camera -> Server | Gửi `accepted: true / false` |
| `OFFER` | Camera | Chứa SDP Offer video/audio |
| `ANSWER` | Parent | Chứa SDP Answer video/audio |
| `ICE_CANDIDATE` | Camera / Parent | Trao đổi ứng viên kết nối mạng ICE |
| `DEVICE_STATUS` | Camera -> Parent | Báo cáo mức pin, trạng thái sạc, nhiệt độ, chất lượng mạng |
| `CONTROL_COMMAND` | Parent -> Camera | Điều khiển: `SWITCH_CAMERA`, `TOGGLE_TORCH`, `SET_AUDIO` |
| `PING` / `PONG` | Client / Server | Heartbeat duy trì kết nối |
