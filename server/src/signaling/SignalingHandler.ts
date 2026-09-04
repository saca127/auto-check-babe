import { WebSocket } from 'ws';
import { PairingManager } from '../pairing/PairingManager';
import { config } from '../config';
import {
  SignalingMessage,
  SignalingMessageType,
  PairingState,
  PairingSession,
} from '../types';

export class SignalingHandler {
  constructor(private pairingManager: PairingManager) {}

  public handleConnection(ws: WebSocket): void {
    let attachedSessionId: string | null = null;
    let attachedRole: 'CAMERA' | 'PARENT' | null = null;
    let attachedSenderId: string | null = null;

    ws.on('message', (data: string | Buffer) => {
      try {
        const message: SignalingMessage = JSON.parse(data.toString());
        this.processMessage(ws, message, (sessionId, role, senderId) => {
          attachedSessionId = sessionId;
          attachedRole = role;
          attachedSenderId = senderId || message.senderId;
        });
      } catch (err: any) {
        this.sendError(ws, 'INVALID_PAYLOAD', 'Message is not valid JSON or violates schema.');
      }
    });

    ws.on('close', () => {
      if (attachedSessionId && attachedRole) {
        this.handleDisconnect(attachedSessionId, attachedRole, attachedSenderId || '', ws);
      }
    });

    ws.on('error', (err) => {
      console.error(`WebSocket error on session ${attachedSessionId}:`, err);
    });
  }

  private processMessage(
    ws: WebSocket,
    message: SignalingMessage,
    setContext: (sessionId: string, role: 'CAMERA' | 'PARENT', senderId?: string) => void
  ): void {
    const { type, sessionId, senderRole, senderId, targetId, payload } = message;

    switch (type) {
      case 'REGISTER_CAMERA': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) {
          this.sendError(ws, 'SESSION_NOT_FOUND', 'Pairing session is invalid or expired.');
          ws.close();
          return;
        }

        session.cameraWs = ws;
        setContext(session.sessionId, 'CAMERA', session.cameraId);

        this.sendMessage(ws, {
          type: 'REGISTER_CAMERA',
          sessionId: session.sessionId,
          senderRole: 'CAMERA',
          senderId: 'SERVER',
          payload: {
            status: 'REGISTERED',
            iceServers: config.iceServers,
            pairingCode: session.pairingCode,
            expiresAt: session.expiresAt,
          },
          timestamp: Date.now(),
        });

        // If Parents are ALREADY waiting in this session, trigger pairing for each
        for (const parent of session.parents.values()) {
          if (parent.ws.readyState === WebSocket.OPEN) {
            console.log(`[Signaling] Camera registered. Connecting waiting parent ${parent.parentId} (${parent.role})...`);
            this.completePairingForParent(session, parent);
          }
        }
        break;
      }

      case 'JOIN_PARENT': {
        let session: PairingSession | undefined;

        if (payload?.pairingCode) {
          session = this.pairingManager.getSessionByCode(payload.pairingCode);
        } else if (sessionId) {
          session = this.pairingManager.getSessionById(sessionId);
        }

        if (!session) {
          this.sendError(ws, 'INVALID_PAIRING_CODE', 'Invalid or expired pairing code/session.');
          ws.close();
          return;
        }

        // Validate token if provided in payload (from QR)
        if (payload?.token && payload.token !== session.authToken) {
          this.sendError(ws, 'UNAUTHORIZED', 'Invalid session authentication token.');
          ws.close();
          return;
        }

        const parentName = payload?.parentName || 'Parent Device';
        const parentResult = this.pairingManager.addParent(session.sessionId, senderId, parentName, ws);
        if (!parentResult) {
          this.sendError(ws, 'INTERNAL_ERROR', 'Failed to register parent session.');
          ws.close();
          return;
        }

        const { parent } = parentResult;
        setContext(session.sessionId, 'PARENT', senderId);

        console.log(`[Signaling] Parent ${senderId} joined session ${session.sessionId} as ${parent.role}. Total parents: ${session.parents.size}`);

        if (!session.cameraWs || session.cameraWs.readyState !== WebSocket.OPEN) {
          console.log(`[Signaling] Parent joined session ${session.sessionId}, waiting for Camera to register...`);
          // Inform parent they are connected and waiting for camera
          this.sendMessage(ws, {
            type: 'JOIN_PARENT',
            sessionId: session.sessionId,
            senderRole: 'SERVER',
            senderId: 'SERVER',
            payload: {
              sessionId: session.sessionId,
              status: 'WAITING_FOR_CAMERA',
              iceServers: config.iceServers,
              cameraId: session.cameraId,
              parentId: parent.parentId,
              assignedRole: parent.role,
            },
            timestamp: Date.now(),
          });
          return;
        }

        // Check if explicit Camera confirmation is needed (only for primary if requested)
        if (payload?.requireConfirmation && parent.role === 'PRIMARY') {
          session.state = PairingState.PARENT_CONNECTING;
          this.sendMessage(session.cameraWs, {
            type: 'PAIRING_CONFIRMATION_REQUEST',
            sessionId: session.sessionId,
            senderRole: 'PARENT',
            senderId,
            payload: {
              parentId: senderId,
              parentName: parent.parentName,
            },
            timestamp: Date.now(),
          });
        } else {
          this.completePairingForParent(session, parent);
        }
        break;
      }

      case 'PAIRING_CONFIRMATION_RESPONSE': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) return;

        const targetParentId = payload?.parentId;
        const targetParent = targetParentId ? session.parents.get(targetParentId) : Array.from(session.parents.values())[0];

        if (payload?.accepted === true && targetParent) {
          this.completePairingForParent(session, targetParent);
        } else if (targetParent) {
          this.sendError(
            targetParent.ws,
            'PAIRING_REJECTED',
            'Camera user rejected the connection request.'
          );
          this.pairingManager.removeParent(session.sessionId, targetParent.parentId);
          targetParent.ws.close();
        }
        break;
      }

      case 'OFFER': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) {
          this.sendError(ws, 'SESSION_NOT_FOUND', 'Session no longer active.');
          return;
        }

        console.log(`[Signaling] OFFER received from ${senderRole} (${senderId}) for target ${targetId || 'ALL'}`);
        if (senderRole === 'CAMERA') {
          if (targetId) {
            const targetParent = session.parents.get(targetId);
            if (targetParent && targetParent.ws.readyState === WebSocket.OPEN) {
              this.sendMessage(targetParent.ws, message);
            }
          } else {
            for (const p of session.parents.values()) {
              if (p.ws.readyState === WebSocket.OPEN) {
                this.sendMessage(p.ws, message);
              }
            }
          }
        } else {
          if (session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
            this.sendMessage(session.cameraWs, message);
          }
        }
        break;
      }

      case 'ICE_CANDIDATE': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) return;

        if (senderRole === 'CAMERA') {
          if (targetId) {
            const targetParent = session.parents.get(targetId);
            if (targetParent && targetParent.ws.readyState === WebSocket.OPEN) {
              this.sendMessage(targetParent.ws, message);
            }
          } else {
            for (const p of session.parents.values()) {
              if (p.ws.readyState === WebSocket.OPEN) {
                this.sendMessage(p.ws, message);
              }
            }
          }
        } else {
          if (session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
            this.sendMessage(session.cameraWs, message);
          }
        }
        break;
      }

      case 'ANSWER': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) {
          this.sendError(ws, 'SESSION_NOT_FOUND', 'Session no longer active.');
          return;
        }

        console.log(`[Signaling] ANSWER received from Parent (${senderId}) routing to Camera`);
        if (session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
          this.sendMessage(session.cameraWs, message);
        }
        break;
      }

      case 'CONTROL_COMMAND': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) return;

        const parent = session.parents.get(senderId);
        if (parent && parent.role !== 'PRIMARY') {
          this.sendError(
            ws,
            'PERMISSION_DENIED',
            'Chỉ thiết bị chính (Primary Parent) mới có quyền điều khiển. Bạn đang ở chế độ xem.'
          );
          return;
        }

        if (session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
          this.sendMessage(session.cameraWs, message);
        }
        break;
      }

      case 'DEVICE_STATUS': {
        const session = this.pairingManager.getSessionById(sessionId);
        if (!session) return;

        // Broadcast status to all parents
        for (const p of session.parents.values()) {
          if (p.ws.readyState === WebSocket.OPEN) {
            this.sendMessage(p.ws, message);
          }
        }
        break;
      }

      case 'PING': {
        if (sessionId) {
          const session = this.pairingManager.getSessionById(sessionId);
          if (session) {
            session.expiresAt = Date.now() + config.pairingTtlMs;
          }
        }
        this.sendMessage(ws, {
          type: 'PONG',
          sessionId,
          senderRole,
          senderId: 'SERVER',
          timestamp: Date.now(),
        });
        break;
      }

      default:
        console.warn(`Unknown message type: ${type}`);
    }
  }

  private completePairingForParent(session: PairingSession, parent: import('../types').ConnectedParent): void {
    const payloadForParent = {
      sessionId: session.sessionId,
      status: 'CONNECTED',
      iceServers: config.iceServers,
      cameraId: session.cameraId,
      cameraName: session.cameraName,
      parentId: parent.parentId,
      parentName: parent.parentName,
      assignedRole: parent.role,
    };

    const payloadForCamera = {
      sessionId: session.sessionId,
      status: 'CONNECTED',
      iceServers: config.iceServers,
      cameraId: session.cameraId,
      cameraName: session.cameraName,
      targetParentId: parent.parentId,
      parentName: parent.parentName,
      assignedRole: parent.role,
    };

    if (parent.ws && parent.ws.readyState === WebSocket.OPEN) {
      this.sendMessage(parent.ws, {
        type: 'JOIN_PARENT',
        sessionId: session.sessionId,
        senderRole: 'SERVER',
        senderId: 'SERVER',
        payload: payloadForParent,
        timestamp: Date.now(),
      });
    }

    if (session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
      this.sendMessage(session.cameraWs, {
        type: 'JOIN_PARENT',
        sessionId: session.sessionId,
        senderRole: 'SERVER',
        senderId: 'SERVER',
        targetId: parent.parentId,
        payload: payloadForCamera,
        timestamp: Date.now(),
      });
    }
  }

  private handleDisconnect(sessionId: string, role: 'CAMERA' | 'PARENT', senderId: string, ws: WebSocket): void {
    const session = this.pairingManager.getSessionById(sessionId);
    if (!session) return;

    if (role === 'CAMERA') {
      if (session.cameraWs === ws) {
        session.cameraWs = undefined;
        session.state = PairingState.DISCONNECTED;
        for (const p of session.parents.values()) {
          if (p.ws.readyState === WebSocket.OPEN) {
            this.sendMessage(p.ws, {
              type: 'DISCONNECT',
              sessionId,
              senderRole: 'CAMERA',
              senderId: session.cameraId,
              payload: { reason: 'Camera disconnected from signaling server.' },
              timestamp: Date.now(),
            });
          }
        }
      }
    } else {
      const { removed, newPrimary } = this.pairingManager.removeParent(sessionId, senderId);
      if (removed && session.cameraWs && session.cameraWs.readyState === WebSocket.OPEN) {
        this.sendMessage(session.cameraWs, {
          type: 'DISCONNECT',
          sessionId,
          senderRole: 'PARENT',
          senderId: removed.parentId,
          targetId: removed.parentId,
          payload: { parentId: removed.parentId, reason: 'Parent disconnected.' },
          timestamp: Date.now(),
        });
      }

      if (newPrimary) {
        console.log(`[Signaling] Promoting parent ${newPrimary.parentId} to PRIMARY`);
        if (newPrimary.ws.readyState === WebSocket.OPEN) {
          this.sendMessage(newPrimary.ws, {
            type: 'ROLE_UPDATE',
            sessionId,
            senderRole: 'SERVER',
            senderId: 'SERVER',
            payload: { role: 'PRIMARY' },
            timestamp: Date.now(),
          });
        }
      }
    }
  }

  private sendMessage(ws: WebSocket, message: SignalingMessage): void {
    if (ws.readyState === WebSocket.OPEN) {
      ws.send(JSON.stringify(message));
    }
  }

  private sendError(ws: WebSocket, code: string, message: string): void {
    this.sendMessage(ws, {
      type: 'ERROR',
      sessionId: '',
      senderRole: 'SERVER',
      senderId: 'SERVER',
      payload: { code, message },
      timestamp: Date.now(),
    });
  }
}
