import { WebSocket } from 'ws';

export type DeviceRole = 'CAMERA' | 'PARENT' | 'SERVER';

export enum PairingState {
  CREATED = 'CREATED',
  WAITING_FOR_PARENT = 'WAITING_FOR_PARENT',
  PARENT_CONNECTING = 'PARENT_CONNECTING',
  AUTHENTICATING = 'AUTHENTICATING',
  CONNECTED = 'CONNECTED',
  DISCONNECTED = 'DISCONNECTED',
  EXPIRED = 'EXPIRED',
  CLOSED = 'CLOSED',
}

export type ParentRole = 'PRIMARY' | 'VIEWER';

export interface ConnectedParent {
  ws: WebSocket;
  parentId: string;
  parentName: string;
  role: ParentRole;
  connectedAt: number;
}

export interface PairingSession {
  sessionId: string;
  pairingCode: string; // 6-digit code e.g. "482913"
  customPass?: string; // Optional permanent parent password
  cameraId: string;
  cameraName: string;
  createdAt: number;
  expiresAt: number; // 5 minutes after creation
  state: PairingState;
  authToken: string; // Cryptographic session token
  cameraWs?: WebSocket;
  parents: Map<string, ConnectedParent>; // key: parentId
  // Legacy single parent compatibility
  parentId?: string;
  parentName?: string;
  parentWs?: WebSocket;
}

export interface IceServerConfig {
  urls: string | string[];
  username?: string;
  credential?: string;
}

export interface QRPairingPayload {
  version: number;
  sessionId: string;
  pairingCode: string;
  customPass?: string;
  cameraId: string;
  serverUrl: string;
  token: string;
  expiresAt: number;
}

// WebSocket Message Types
export type SignalingMessageType =
  | 'REGISTER_CAMERA'
  | 'JOIN_PARENT'
  | 'PAIRING_CONFIRMATION_REQUEST'
  | 'PAIRING_CONFIRMATION_RESPONSE'
  | 'OFFER'
  | 'ANSWER'
  | 'ICE_CANDIDATE'
  | 'CONTROL_COMMAND'
  | 'DEVICE_STATUS'
  | 'PING'
  | 'PONG'
  | 'ERROR'
  | 'ROLE_UPDATE'
  | 'DISCONNECT';

export interface SignalingMessage {
  type: SignalingMessageType;
  sessionId: string;
  senderRole: DeviceRole;
  senderId: string;
  targetId?: string; // Target specific parentId or cameraId
  payload?: any;
  timestamp: number;
}

export interface ControlCommandPayload {
  action: 'SWITCH_CAMERA' | 'TOGGLE_TORCH' | 'SET_AUDIO' | 'SET_RESOLUTION' | 'REQUEST_KEYFRAME';
  value?: any;
}

export interface DeviceStatusPayload {
  batteryLevel: number;
  isCharging: boolean;
  temperatureCelsius?: number;
  networkQuality: 'EXCELLENT' | 'GOOD' | 'POOR' | 'DISCONNECTED';
  isMicMuted: boolean;
  isStreaming: boolean;
  activeCamera: 'FRONT' | 'BACK';
}
