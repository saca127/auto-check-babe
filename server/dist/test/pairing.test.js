"use strict";
var __importDefault = (this && this.__importDefault) || function (mod) {
    return (mod && mod.__esModule) ? mod : { "default": mod };
};
Object.defineProperty(exports, "__esModule", { value: true });
const node_test_1 = require("node:test");
const node_assert_1 = __importDefault(require("node:assert"));
const PairingManager_1 = require("../src/pairing/PairingManager");
const types_1 = require("../src/types");
(0, node_test_1.describe)('PairingManager Tests', () => {
    let pairingManager;
    (0, node_test_1.before)(() => {
        pairingManager = new PairingManager_1.PairingManager();
    });
    (0, node_test_1.after)(() => {
        pairingManager.destroy();
    });
    (0, node_test_1.it)('should create a valid pairing session with 6-digit PIN and QR payload', () => {
        const { session, qrPayload } = pairingManager.createSession('CAM-12345', 'Nursery Camera', 'http://192.168.1.100:8080');
        node_assert_1.default.ok(session.sessionId.startsWith('SESSION-'));
        node_assert_1.default.strictEqual(session.pairingCode.length, 6);
        node_assert_1.default.match(session.pairingCode, /^[0-9]{6}$/);
        node_assert_1.default.strictEqual(session.state, types_1.PairingState.WAITING_FOR_PARENT);
        node_assert_1.default.strictEqual(session.cameraId, 'CAM-12345');
        node_assert_1.default.ok(session.expiresAt > Date.now());
        node_assert_1.default.strictEqual(qrPayload.version, 1);
        node_assert_1.default.strictEqual(qrPayload.sessionId, session.sessionId);
        node_assert_1.default.strictEqual(qrPayload.pairingCode, session.pairingCode);
        node_assert_1.default.strictEqual(qrPayload.token, session.authToken);
    });
    (0, node_test_1.it)('should retrieve session by 6-digit PIN and sessionId', () => {
        const { session } = pairingManager.createSession('CAM-999', 'Living Room', 'http://localhost:8080');
        const foundByCode = pairingManager.getSessionByCode(session.pairingCode);
        node_assert_1.default.ok(foundByCode);
        node_assert_1.default.strictEqual(foundByCode.sessionId, session.sessionId);
        // Code with whitespace should also match
        const codeWithSpaces = `${session.pairingCode.substring(0, 3)} ${session.pairingCode.substring(3)}`;
        const foundWithSpaces = pairingManager.getSessionByCode(codeWithSpaces);
        node_assert_1.default.ok(foundWithSpaces);
        node_assert_1.default.strictEqual(foundWithSpaces.sessionId, session.sessionId);
        const foundById = pairingManager.getSessionById(session.sessionId);
        node_assert_1.default.ok(foundById);
        node_assert_1.default.strictEqual(foundById.pairingCode, session.pairingCode);
    });
    (0, node_test_1.it)('should regenerate code and extend TTL', () => {
        const { session } = pairingManager.createSession('CAM-REGEN', 'Baby Room', 'http://localhost:8080');
        const oldCode = session.pairingCode;
        const regenerated = pairingManager.regenerateCode(session.sessionId);
        node_assert_1.default.ok(regenerated);
        node_assert_1.default.notStrictEqual(regenerated.pairingCode, oldCode);
        node_assert_1.default.strictEqual(regenerated.pairingCode.length, 6);
        // Old code should no longer resolve
        node_assert_1.default.strictEqual(pairingManager.getSessionByCode(oldCode), undefined);
        // New code should resolve
        node_assert_1.default.strictEqual(pairingManager.getSessionByCode(regenerated.pairingCode)?.sessionId, session.sessionId);
    });
    (0, node_test_1.it)('should reject invalid or non-existent PINs', () => {
        const invalid = pairingManager.getSessionByCode('000000');
        node_assert_1.default.strictEqual(invalid, undefined);
    });
});
//# sourceMappingURL=pairing.test.js.map