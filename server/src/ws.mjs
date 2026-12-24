import crypto from 'node:crypto';
import { verifyJwt } from './security.mjs';

const WS_GUID = '258EAFA5-E914-47DA-95CC-4ABCA5DC85B1';

function encodeFrame(opcode, payloadBuffer) {
  const len = payloadBuffer.length;
  let header;
  if (len < 126) {
    header = Buffer.alloc(2);
    header[0] = 0x80 | opcode;
    header[1] = len;
  } else if (len < 65536) {
    header = Buffer.alloc(4);
    header[0] = 0x80 | opcode;
    header[1] = 126;
    header.writeUInt16BE(len, 2);
  } else {
    header = Buffer.alloc(10);
    header[0] = 0x80 | opcode;
    header[1] = 127;
    header.writeBigUInt64BE(BigInt(len), 2);
  }
  return Buffer.concat([header, payloadBuffer]);
}

function decodeFrames(buffer) {
  const frames = [];
  let offset = 0;
  while (offset + 2 <= buffer.length) {
    const first = buffer[offset];
    const second = buffer[offset + 1];
    const opcode = first & 0x0f;
    const masked = (second & 0x80) !== 0;
    let payloadLen = second & 0x7f;
    let headerLen = 2;

    if (payloadLen === 126) {
      if (offset + 4 > buffer.length) break;
      payloadLen = buffer.readUInt16BE(offset + 2);
      headerLen = 4;
    } else if (payloadLen === 127) {
      if (offset + 10 > buffer.length) break;
      payloadLen = Number(buffer.readBigUInt64BE(offset + 2));
      headerLen = 10;
    }

    if (payloadLen > 1024 * 1024) {
      throw new Error('WebSocket frame too large');
    }

    const maskLen = masked ? 4 : 0;
    const totalLen = headerLen + maskLen + payloadLen;
    if (offset + totalLen > buffer.length) break;

    let payload = buffer.subarray(offset + headerLen + maskLen, offset + totalLen);
    if (masked) {
      const mask = buffer.subarray(offset + headerLen, offset + headerLen + 4);
      const unmasked = Buffer.alloc(payloadLen);
      for (let i = 0; i < payloadLen; i++) {
        unmasked[i] = payload[i] ^ mask[i % 4];
      }
      payload = unmasked;
    }

    frames.push({ opcode, payload });
    offset += totalLen;
  }
  return { frames, remaining: buffer.subarray(offset) };
}

export class WebSocketHub {
  constructor({ db, config }) {
    this.db = db;
    this.config = config;
    this.clients = new Set(); // { socket, userId, deviceId, sessionId, isAlive }
    this.userSockets = new Map(); // userId -> Set<client>
    this.callRooms = new Map(); // callId -> Set<client>
    this.heartbeat = setInterval(() => this._pingAll(), 30_000);
    if (this.heartbeat.unref) this.heartbeat.unref();
  }

  handleUpgrade(req, socket, head) {
    const reqUrl = new URL(req.url || '/', 'http://localhost');
    if (reqUrl.pathname !== '/ws') {
      socket.write('HTTP/1.1 404 Not Found\r\n\r\n');
      socket.destroy();
      return;
    }

    const key = req.headers['sec-websocket-key'];
    if (!key) {
      socket.write('HTTP/1.1 400 Bad Request\r\n\r\n');
      socket.destroy();
      return;
    }

    const authHeader = req.headers.authorization || '';
    const bearer = authHeader.startsWith('Bearer ') ? authHeader.slice(7).trim() : '';
    const token = bearer || reqUrl.searchParams.get('token') || '';
    const claims = verifyJwt(token, this.config.jwtAccessSecret);
    if (!claims || claims.type !== 'access') {
      socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
      socket.destroy();
      return;
    }

    const session = this.db.list('sessions').find((s) => s.id === claims.sid && !s.revokedAt);
    if (!session) {
      socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
      socket.destroy();
      return;
    }

    const accept = crypto.createHash('sha1').update(key + WS_GUID).digest('base64');
    socket.write(
      'HTTP/1.1 101 Switching Protocols\r\n' +
        'Upgrade: websocket\r\n' +
        'Connection: Upgrade\r\n' +
        `Sec-WebSocket-Accept: ${accept}\r\n\r\n`
    );

    const client = {
      socket,
      userId: claims.sub,
      deviceId: claims.did || null,
      sessionId: claims.sid,
      isAlive: true,
      buffer: head && head.length ? Buffer.from(head) : Buffer.alloc(0),
      joinedCalls: new Set(),
      eventWindowStart: Date.now(),
      eventCount: 0,
    };

    this.clients.add(client);
    if (!this.userSockets.has(client.userId)) this.userSockets.set(client.userId, new Set());
    this.userSockets.get(client.userId).add(client);

    this._send(client, {
      event: 'connection:ready',
      payload: { userId: client.userId, deviceId: client.deviceId, serverTime: new Date().toISOString() },
    });
    this._broadcastPresence(client.userId, 'online');

    socket.on('data', (chunk) => {
      client.buffer = Buffer.concat([client.buffer, chunk]);
      try {
        const { frames, remaining } = decodeFrames(client.buffer);
        client.buffer = remaining;
        for (const frame of frames) {
          this._handleFrame(client, frame);
        }
      } catch {
        socket.destroy();
      }
    });

    socket.on('close', () => this._cleanupClient(client));
    socket.on('error', () => this._cleanupClient(client));
  }

  _handleFrame(client, frame) {
    if (frame.opcode === 0x08) {
      client.socket.end(encodeFrame(0x08, Buffer.alloc(0)));
      this._cleanupClient(client);
      return;
    }
    if (frame.opcode === 0x09) {
      client.socket.write(encodeFrame(0x0a, frame.payload));
      return;
    }
    if (frame.opcode === 0x0a) {
      client.isAlive = true;
      return;
    }
    if (frame.opcode !== 0x01) return;

    // Rate limit per socket (60 events / 10 sec)
    const now = Date.now();
    if (now - client.eventWindowStart > 10_000) {
      client.eventWindowStart = now;
      client.eventCount = 0;
    }
    client.eventCount += 1;
    if (client.eventCount > 60) {
      this._send(client, { event: 'error', payload: { code: 'RATE_LIMITED' } });
      return;
    }

    let msg;
    try {
      msg = JSON.parse(frame.payload.toString('utf8'));
    } catch {
      return;
    }
    const { event, payload = {} } = msg || {};
    if (!event || typeof event !== 'string') return;

    if (event === 'ping') {
      this._send(client, { event: 'pong', payload: { t: Date.now() } });
      return;
    }

    if (event === 'conversation:typing' || event === 'conversation:recording_voice') {
      const convId = payload.conversationId;
      if (!this._isMember(convId, client.userId)) return;
      this.broadcastToConversation(convId, event, {
        conversationId: convId,
        userId: client.userId,
        active: Boolean(payload.active),
      }, client.userId);
      return;
    }

    // WebRTC signaling relay strictly authorized to call participants
    if (event === 'call:join_room') {
      const callId = payload.callId;
      const part = this.db.list('call_participants').find((p) => p.callId === callId && p.userId === client.userId && p.approvalState === 'approved');
      if (!part) return;
      if (!this.callRooms.has(callId)) this.callRooms.set(callId, new Set());
      this.callRooms.get(callId).add(client);
      client.joinedCalls.add(callId);
      this._broadcastToCall(callId, 'call:participant_joined', { callId, userId: client.userId }, client);
      return;
    }

    if (event === 'call:signal') {
      const { callId, targetUserId, signalType, data } = payload;
      if (!client.joinedCalls.has(callId)) return;
      const room = this.callRooms.get(callId);
      if (!room) return;
      for (const peer of room) {
        if (peer !== client && (!targetUserId || peer.userId === targetUserId)) {
          this._send(peer, {
            event: 'call:signal',
            payload: { callId, fromUserId: client.userId, signalType, data },
          });
        }
      }
      return;
    }

    if (event === 'call:screen_share' || event === 'call:hand_raise' || event === 'call:reaction') {
      const { callId } = payload;
      if (!client.joinedCalls.has(callId)) return;
      this._broadcastToCall(callId, event, { ...payload, userId: client.userId }, null);
    }
  }

  _isMember(conversationId, userId) {
    if (!conversationId) return false;
    return this.db.list('conversation_members').some((m) => m.conversationId === conversationId && m.userId === userId && !m.leftAt);
  }

  _send(client, obj) {
    if (!client.socket || client.socket.destroyed) return;
    try {
      const data = Buffer.from(JSON.stringify(obj), 'utf8');
      client.socket.write(encodeFrame(0x01, data));
    } catch {
      // ignore closed socket
    }
  }

  _broadcastToCall(callId, event, payload, excludeClient) {
    const room = this.callRooms.get(callId);
    if (!room) return;
    for (const peer of room) {
      if (peer !== excludeClient) this._send(peer, { event, payload });
    }
  }

  _broadcastPresence(userId, state) {
    const privacy = this.db.list('privacy_settings').find((p) => p.userId === userId);
    if (privacy && privacy.onlineVisibility === 'nobody') return;
    const convIds = new Set(
      this.db.list('conversation_members').filter((m) => m.userId === userId && !m.leftAt).map((m) => m.conversationId)
    );
    const peerIds = new Set();
    for (const m of this.db.list('conversation_members')) {
      if (convIds.has(m.conversationId) && m.userId !== userId && !m.leftAt) {
        peerIds.add(m.userId);
      }
    }
    for (const pid of peerIds) {
      this.sendToUser(pid, 'conversation:presence_updated', { userId, state, at: new Date().toISOString() });
    }
  }

  sendToUser(userId, event, payload) {
    const sockets = this.userSockets.get(userId);
    if (!sockets) return;
    for (const client of sockets) {
      this._send(client, { event, payload });
    }
  }

  broadcastToConversation(conversationId, event, payload, excludeUserId = null) {
    const members = this.db.list('conversation_members').filter((m) => m.conversationId === conversationId && !m.leftAt);
    for (const m of members) {
      if (excludeUserId && m.userId === excludeUserId) continue;
      this.sendToUser(m.userId, event, payload);
    }
  }

  revokeDevice(userId, deviceId) {
    const sockets = this.userSockets.get(userId);
    if (!sockets) return;
    for (const client of Array.from(sockets)) {
      if (!deviceId || client.deviceId === deviceId) {
        this._send(client, { event: 'device:revoked', payload: { deviceId } });
        client.socket.end();
        this._cleanupClient(client);
      }
    }
  }

  _pingAll() {
    for (const client of Array.from(this.clients)) {
      if (!client.isAlive) {
        client.socket.destroy();
        this._cleanupClient(client);
        continue;
      }
      client.isAlive = false;
      try {
        client.socket.write(encodeFrame(0x09, Buffer.alloc(0)));
      } catch {
        this._cleanupClient(client);
      }
    }
  }

  _cleanupClient(client) {
    if (!this.clients.has(client)) return;
    this.clients.delete(client);
    const set = this.userSockets.get(client.userId);
    if (set) {
      set.delete(client);
      if (set.size === 0) {
        this.userSockets.delete(client.userId);
        this._broadcastPresence(client.userId, 'offline');
      }
    }
    for (const callId of client.joinedCalls) {
      const room = this.callRooms.get(callId);
      if (room) {
        room.delete(client);
        this._broadcastToCall(callId, 'call:participant_left', { callId, userId: client.userId }, null);
        if (room.size === 0) this.callRooms.delete(callId);
      }
    }
    client.joinedCalls.clear();
  }

  getActiveConnectionsCount() {
    return this.clients.size;
  }

  close() {
    clearInterval(this.heartbeat);
    for (const client of Array.from(this.clients)) {
      try { client.socket.destroy(); } catch {}
    }
    this.clients.clear();
    this.userSockets.clear();
    this.callRooms.clear();
  }
}
