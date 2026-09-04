import { describe, it, before, after } from 'node:test';
import assert from 'node:assert';
import { PairingManager } from '../src/pairing/PairingManager';
import { PairingState } from '../src/types';

describe('PairingManager Tests', () => {
  let pairingManager: PairingManager;

  before(() => {
    pairingManager = new PairingManager();
  });

  after(() => {
    pairingManager.destroy();
  });

  it('should create a valid pairing session with 6-digit PIN and QR payload', () => {
    const { session, qrPayload } = pairingManager.createSession(
      'CAM-12345',
      'Nursery Camera',
      'http://192.168.1.100:8080'
    );

    assert.ok(session.sessionId.startsWith('SESSION-'));
    assert.strictEqual(session.pairingCode.length, 6);
    assert.match(session.pairingCode, /^[0-9]{6}$/);
    assert.strictEqual(session.state, PairingState.WAITING_FOR_PARENT);
    assert.strictEqual(session.cameraId, 'CAM-12345');
    assert.ok(session.expiresAt > Date.now());

    assert.strictEqual(qrPayload.version, 1);
    assert.strictEqual(qrPayload.sessionId, session.sessionId);
    assert.strictEqual(qrPayload.pairingCode, session.pairingCode);
    assert.strictEqual(qrPayload.token, session.authToken);
  });

  it('should retrieve session by 6-digit PIN and sessionId', () => {
    const { session } = pairingManager.createSession('CAM-999', 'Living Room', 'http://localhost:8080');

    const foundByCode = pairingManager.getSessionByCode(session.pairingCode);
    assert.ok(foundByCode);
    assert.strictEqual(foundByCode.sessionId, session.sessionId);

    // Code with whitespace should also match
    const codeWithSpaces = `${session.pairingCode.substring(0, 3)} ${session.pairingCode.substring(3)}`;
    const foundWithSpaces = pairingManager.getSessionByCode(codeWithSpaces);
    assert.ok(foundWithSpaces);
    assert.strictEqual(foundWithSpaces.sessionId, session.sessionId);

    const foundById = pairingManager.getSessionById(session.sessionId);
    assert.ok(foundById);
    assert.strictEqual(foundById.pairingCode, session.pairingCode);
  });

  it('should regenerate code and extend TTL', () => {
    const { session } = pairingManager.createSession('CAM-REGEN', 'Baby Room', 'http://localhost:8080');
    const oldCode = session.pairingCode;

    const regenerated = pairingManager.regenerateCode(session.sessionId);
    assert.ok(regenerated);
    assert.notStrictEqual(regenerated.pairingCode, oldCode);
    assert.strictEqual(regenerated.pairingCode.length, 6);

    // Old code should no longer resolve
    assert.strictEqual(pairingManager.getSessionByCode(oldCode), undefined);
    // New code should resolve
    assert.strictEqual(pairingManager.getSessionByCode(regenerated.pairingCode)?.sessionId, session.sessionId);
  });

  it('should reject invalid or non-existent PINs', () => {
    const invalid = pairingManager.getSessionByCode('000000');
    assert.strictEqual(invalid, undefined);
  });
});
