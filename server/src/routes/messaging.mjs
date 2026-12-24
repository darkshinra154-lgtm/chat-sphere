import { matchRoute, publicUser, readJsonBody, requireAuth, sendError, sendJson } from '../httpUtils.mjs';
import { sanitizeString } from '../security.mjs';

function isMember(db, conversationId, userId) {
  return db.list('conversation_members').find((m) => m.conversationId === conversationId && m.userId === userId && !m.leftAt) || null;
}

function enrichConversation(db, conv, viewerId) {
  const members = db.list('conversation_members').filter((m) => m.conversationId === conv.id && !m.leftAt);
  const myMem = members.find((m) => m.userId === viewerId) || {};
  const msgs = db.getMessages(conv.id).filter((m) => !m.hiddenFor?.includes(viewerId));
  const lastMsg = msgs.length ? msgs[msgs.length - 1] : null;
  const unreadCount = msgs.filter((m) => !m.deletedAt && m.senderUserId !== viewerId && (m.sequenceNumber || 0) > (myMem.lastReadSeq || 0)).length;

  let displayTitle = conv.title || '';
  let peerUser = null;
  if (conv.type === 'direct') {
    const peerMem = members.find((m) => m.userId !== viewerId) || members[0];
    if (peerMem) {
      const u = db.list('users').find((x) => x.id === peerMem.userId);
      if (u) {
        peerUser = publicUser(u);
        displayTitle = u.displayName;
      }
    }
  }

  return {
    ...conv,
    displayTitle,
    peerUser,
    memberCount: members.length,
    myRole: myMem.role || 'member',
    mutedUntil: myMem.mutedUntil || null,
    archivedAt: myMem.archivedAt || null,
    pinnedOrder: myMem.pinnedOrder ?? null,
    favorite: Boolean(myMem.favorite),
    locked: Boolean(myMem.locked),
    listIds: myMem.listIds || [],
    unreadCount,
    lastMessage: lastMsg ? {
      id: lastMsg.id,
      senderUserId: lastMsg.senderUserId,
      messageType: lastMsg.messageType,
      ciphertextPayload: lastMsg.ciphertextPayload || null,
      preview: lastMsg.deletedAt ? 'تم حذف هذه الرسالة' : (lastMsg.encrypted ? '🔒 رسالة مشفرة' : (lastMsg.payload?.text || lastMsg.messageType)),
      createdAt: lastMsg.createdAt,
      encrypted: Boolean(lastMsg.encrypted),
      deletedAt: lastMsg.deletedAt || null,
      sequenceNumber: lastMsg.sequenceNumber,
    } : null,
  };
}

export async function handleMessagingRoutes({ req, res, pathname, url, method, db, config, wsHub, requestId }) {
  // Custom chat lists
  if (method === 'GET' && pathname === '/v1/lists') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const lists = db.list('custom_lists').filter((l) => l.userId === auth.user.id);
    sendJson(res, 200, { lists });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/lists') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const list = {
      id: db.newId('lst'),
      userId: auth.user.id,
      name: sanitizeString(body.name, 40) || 'قائمة مخصصة',
      color: sanitizeString(body.color || '#0E4D5C', 16),
      createdAt: new Date().toISOString(),
    };
    db.list('custom_lists').push(list);
    db.markDirty('custom_lists');
    await db.commit();
    sendJson(res, 201, { list });
    return true;
  }

  // List conversations
  if (method === 'GET' && pathname === '/v1/conversations') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const memConvIds = new Set(db.list('conversation_members').filter((m) => m.userId === auth.user.id && !m.leftAt).map((m) => m.conversationId));
    const list = db.list('conversations')
      .filter((c) => memConvIds.has(c.id))
      .map((c) => enrichConversation(db, c, auth.user.id))
      .sort((a, b) => {
        if ((a.pinnedOrder ?? 999) !== (b.pinnedOrder ?? 999)) return (a.pinnedOrder ?? 999) - (b.pinnedOrder ?? 999);
        return new Date(b.lastActivityAt).getTime() - new Date(a.lastActivityAt).getTime();
      });
    sendJson(res, 200, { conversations: list });
    return true;
  }

  // Create direct conversation (or self notes space)
  if (method === 'POST' && pathname === '/v1/conversations') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const peerUserId = body.peerUserId ? String(body.peerUserId) : auth.user.id;
    const isSelf = peerUserId === auth.user.id;

    if (!isSelf) {
      const blocked = db.list('blocks').some((b) => (b.blockerUserId === auth.user.id && b.blockedUserId === peerUserId) || (b.blockerUserId === peerUserId && b.blockedUserId === auth.user.id));
      if (blocked) { sendError(res, 403, 'BLOCKED', 'لا يمكن بدء المحادثة بسبب الحظر.', requestId); return true; }
      const peer = db.list('users').find((u) => u.id === peerUserId && u.accountState === 'active');
      if (!peer) { sendError(res, 404, 'USER_NOT_FOUND', 'المستخدم غير موجود.', requestId); return true; }

      // Return existing direct chat if present
      const existing = db.list('conversations').find((c) => {
        if (c.type !== 'direct') return false;
        const mems = db.list('conversation_members').filter((m) => m.conversationId === c.id && !m.leftAt).map((m) => m.userId);
        return mems.length === 2 && mems.includes(auth.user.id) && mems.includes(peerUserId);
      });
      if (existing) {
        sendJson(res, 200, { conversation: enrichConversation(db, existing, auth.user.id) });
        return true;
      }
    }

    const conv = {
      id: db.newId('cnv'),
      type: isSelf ? 'notes' : 'direct',
      title: isSelf ? 'مساحة ملاحظاتي' : '',
      avatarMediaId: null,
      createdBy: auth.user.id,
      createdAt: new Date().toISOString(),
      lastActivityAt: new Date().toISOString(),
      conversationState: 'active',
      encryptionMode: db.isFlagEnabled('e2ee_enabled') ? 'e2ee' : 'tls_only',
      disappearingHours: 0,
      restrictedMode: false,
    };
    db.list('conversations').push(conv);
    db.list('conversation_members').push({
      conversationId: conv.id,
      userId: auth.user.id,
      role: 'owner',
      joinedAt: conv.createdAt,
      leftAt: null,
      lastReadSeq: 0,
      mutedUntil: null,
      archivedAt: null,
      pinnedOrder: null,
      favorite: false,
      locked: false,
      listIds: [],
    });
    if (!isSelf) {
      db.list('conversation_members').push({
        conversationId: conv.id,
        userId: peerUserId,
        role: 'member',
        joinedAt: conv.createdAt,
        leftAt: null,
        lastReadSeq: 0,
        mutedUntil: null,
        archivedAt: null,
        pinnedOrder: null,
        favorite: false,
        locked: false,
        listIds: [],
      });
    }
    db.markDirty('conversations');
    db.markDirty('conversation_members');
    await db.commit();

    const enriched = enrichConversation(db, conv, auth.user.id);
    wsHub.broadcastToConversation(conv.id, 'conversation:created', { conversation: enriched });
    sendJson(res, 201, { conversation: enriched });
    return true;
  }

  // Update conversation member flags (archive/mute/pin/favorite/lock/listIds) or disappearing timer
  const convAction = /^\/v1\/conversations\/([^/]+)\/(archive|mute|pin|favorite|lock|settings)$/.exec(pathname);
  if (method === 'POST' && convAction) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const [, convId, action] = convAction;
    const mem = isMember(db, convId, auth.user.id);
    if (!mem) { sendError(res, 403, 'FORBIDDEN', 'لست عضوًا في هذه المحادثة.', requestId); return true; }
    const conv = db.list('conversations').find((c) => c.id === convId);
    const body = await readJsonBody(req);

    if (action === 'archive') mem.archivedAt = body.archived === false ? null : new Date().toISOString();
    if (action === 'mute') mem.mutedUntil = body.hours ? new Date(Date.now() + Number(body.hours) * 3600_000).toISOString() : (body.forever ? '9999-12-31T00:00:00.000Z' : null);
    if (action === 'pin') mem.pinnedOrder = body.pinned === false ? null : 1;
    if (action === 'favorite') mem.favorite = body.favorite !== false;
    if (action === 'lock') mem.locked = Boolean(body.locked);
    if (action === 'settings' && conv) {
      if (body.disappearingHours !== undefined) conv.disappearingHours = Number(body.disappearingHours) || 0;
      if (body.restrictedMode !== undefined) conv.restrictedMode = Boolean(body.restrictedMode);
      if (Array.isArray(body.listIds)) mem.listIds = body.listIds.map(String);
      db.markDirty('conversations');
    }
    db.markDirty('conversation_members');
    await db.commit();
    sendJson(res, 200, { conversation: enrichConversation(db, conv, auth.user.id) });
    return true;
  }

  // Get messages with cursor pagination & optional search
  const msgListParams = matchRoute('/v1/conversations/:conversationId/messages', pathname);
  if (method === 'GET' && msgListParams) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const convId = msgListParams.conversationId;
    if (!isMember(db, convId, auth.user.id)) {
      sendError(res, 403, 'FORBIDDEN', 'غير مصرح لك بقراءة هذه المحادثة.', requestId);
      return true;
    }

    const q = sanitizeString(url.searchParams.get('q') || '', 100).toLowerCase();
    const limit = Math.min(100, Math.max(1, Number(url.searchParams.get('limit') || 50)));
    const beforeSeq = url.searchParams.get('beforeSeq') ? Number(url.searchParams.get('beforeSeq')) : Infinity;

    const reactionsAll = db.list('message_reactions');
    const pinsAll = db.list('message_pins').filter((p) => p.conversationId === convId);
    const starsAll = new Set(db.list('starred_messages').filter((s) => s.userId === auth.user.id).map((s) => s.messageId));

    let msgs = db.getMessages(convId)
      .filter((m) => !m.hiddenFor?.includes(auth.user.id))
      .filter((m) => (m.sequenceNumber || 0) < beforeSeq);

    if (q) {
      msgs = msgs.filter((m) => !m.encrypted && !m.deletedAt && String(m.payload?.text || '').toLowerCase().includes(q));
    }

    const slice = msgs.slice(-limit).map((m) => ({
      ...m,
      reactions: reactionsAll.filter((r) => r.messageId === m.id),
      pinned: pinsAll.some((p) => p.messageId === m.id),
      starred: starsAll.has(m.id),
    }));

    sendJson(res, 200, {
      messages: slice,
      pinnedMessages: pinsAll,
      hasMore: msgs.length > limit,
      nextBeforeSeq: slice.length ? slice[0].sequenceNumber : null,
    });
    return true;
  }

  // Send message (Idempotent via clientMessageId)
  if (method === 'POST' && msgListParams) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const convId = msgListParams.conversationId;
    const mem = isMember(db, convId, auth.user.id);
    if (!mem) { sendError(res, 403, 'FORBIDDEN', 'لست عضوًا في هذه المحادثة.', requestId); return true; }

    const conv = db.list('conversations').find((c) => c.id === convId);
    if (!conv) { sendError(res, 404, 'CONVERSATION_NOT_FOUND', 'المحادثة غير موجودة.', requestId); return true; }

    // Enforce group send permission server-side
    const perm = db.list('conversation_permissions').find((p) => p.conversationId === convId && p.permissionKey === 'send_messages');
    if (perm && perm.policyValue === 'admins_only' && !['owner', 'admin', 'moderator'].includes(mem.role)) {
      sendError(res, 403, 'ADMINS_ONLY', 'الإرسال في هذه المجموعة متاح للمسؤولين فقط.', requestId);
      return true;
    }

    const body = await readJsonBody(req);
    const clientMessageId = sanitizeString(body.clientMessageId || '', 80) || db.newId('cmsg');
    const shard = db.getMessages(convId);
    const dup = shard.find((m) => m.senderUserId === auth.user.id && m.clientMessageId === clientMessageId);
    if (dup) {
      sendJson(res, 200, { message: dup, deduplicated: true });
      return true;
    }

    const sequenceNumber = shard.length ? (shard[shard.length - 1].sequenceNumber || 0) + 1 : 1;
    const expiresAt = conv.disappearingHours > 0
      ? new Date(Date.now() + conv.disappearingHours * 3600_000).toISOString()
      : (body.expiresAt || null);

    const msg = {
      id: db.newId('msg'),
      conversationId: convId,
      senderUserId: auth.user.id,
      clientMessageId,
      sequenceNumber,
      messageType: sanitizeString(body.messageType || 'text', 32),
      encrypted: Boolean(body.ciphertextPayload),
      ciphertextPayload: body.ciphertextPayload || null,
      payload: body.ciphertextPayload ? null : (body.payload || { text: sanitizeString(body.text || '', 8000) }),
      mediaId: body.mediaId || null,
      viewOnce: Boolean(body.viewOnce),
      replyToMessageId: body.replyToMessageId || null,
      forwardedFromRef: body.forwardedFromRef || null,
      mentionsAll: Boolean(body.mentionsAll),
      createdAt: new Date().toISOString(),
      editedAt: null,
      deletedAt: null,
      expiresAt,
      hiddenFor: [],
      status: 'sent',
    };

    shard.push(msg);
    conv.lastActivityAt = msg.createdAt;
    mem.lastReadSeq = Math.max(mem.lastReadSeq || 0, sequenceNumber);
    db.markMessagesDirty(convId);
    db.markDirty('conversations');
    db.markDirty('conversation_members');
    await db.commit();

    wsHub.broadcastToConversation(convId, 'message:new', { message: msg });
    sendJson(res, 201, { message: msg });
    return true;
  }

  // Edit / Delete message
  const singleMsgParams = matchRoute('/v1/messages/:messageId', pathname);
  if (singleMsgParams && (method === 'PATCH' || method === 'DELETE')) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = method === 'PATCH' ? await readJsonBody(req) : {};
    const convId = url.searchParams.get('conversationId') || body.conversationId;
    if (!convId || !isMember(db, convId, auth.user.id)) {
      sendError(res, 403, 'FORBIDDEN', 'غير مصرح لك.', requestId);
      return true;
    }
    const shard = db.getMessages(convId);
    const msg = shard.find((m) => m.id === singleMsgParams.messageId);
    if (!msg) { sendError(res, 404, 'MESSAGE_NOT_FOUND', 'الرسالة غير موجودة.', requestId); return true; }

    if (method === 'PATCH') {
      if (msg.senderUserId !== auth.user.id) { sendError(res, 403, 'FORBIDDEN', 'يمكن تعديل رسائلك فقط.', requestId); return true; }
      const editWindowMin = db.getFlags().message_edit_window_min?.config?.minutes || 15;
      const ageMin = (Date.now() - new Date(msg.createdAt).getTime()) / 60_000;
      if (ageMin > editWindowMin) {
        sendError(res, 400, 'EDIT_WINDOW_EXPIRED', `انتهت نافذة التعديل (${editWindowMin} دقيقة).`, requestId);
        return true;
      }
      if (body.ciphertextPayload) {
        msg.ciphertextPayload = body.ciphertextPayload;
      } else {
        msg.payload = { ...(msg.payload || {}), text: sanitizeString(body.text || '', 8000) };
      }
      msg.editedAt = new Date().toISOString();
      db.markMessagesDirty(convId);
      await db.commit();
      wsHub.broadcastToConversation(convId, 'message:edited', { message: msg });
      sendJson(res, 200, { message: msg });
      return true;
    }

    const forEveryone = url.searchParams.get('scope') === 'everyone';
    if (forEveryone) {
      if (msg.senderUserId !== auth.user.id) { sendError(res, 403, 'FORBIDDEN', 'الحذف لدى الجميع للمرسل فقط.', requestId); return true; }
      msg.deletedAt = new Date().toISOString();
      msg.payload = null;
      msg.ciphertextPayload = null;
      db.markMessagesDirty(convId);
      await db.commit();
      wsHub.broadcastToConversation(convId, 'message:deleted', { conversationId: convId, messageId: msg.id, scope: 'everyone' });
    } else {
      msg.hiddenFor = Array.from(new Set([...(msg.hiddenFor || []), auth.user.id]));
      db.markMessagesDirty(convId);
      await db.commit();
    }
    sendJson(res, 200, { ok: true });
    return true;
  }

  // Reactions / Pin / Star / Read receipt
  const msgSub = /^\/v1\/messages\/([^/]+)\/(reactions|pin|star|read)$/.exec(pathname);
  if (method === 'POST' && msgSub) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const [, messageId, action] = msgSub;
    const body = await readJsonBody(req);
    const convId = body.conversationId;
    const mem = isMember(db, convId, auth.user.id);
    if (!mem) { sendError(res, 403, 'FORBIDDEN', 'غير مصرح.', requestId); return true; }

    if (action === 'reactions') {
      const emoji = sanitizeString(body.reactionCode || '', 16);
      const list = db.list('message_reactions');
      const idx = list.findIndex((r) => r.messageId === messageId && r.userId === auth.user.id);
      if (!emoji) {
        if (idx >= 0) list.splice(idx, 1);
      } else if (idx >= 0) {
        list[idx].reactionCode = emoji;
      } else {
        list.push({ id: db.newId('rxn'), messageId, conversationId: convId, userId: auth.user.id, reactionCode: emoji, createdAt: new Date().toISOString() });
      }
      db.markDirty('message_reactions');
      await db.commit();
      wsHub.broadcastToConversation(convId, 'message:reaction_updated', { conversationId: convId, messageId, userId: auth.user.id, reactionCode: emoji });
      sendJson(res, 200, { ok: true });
      return true;
    }

    if (action === 'pin') {
      const maxPins = db.getFlags().pinned_messages_limit?.config?.maxPinned || 3;
      const pins = db.list('message_pins');
      const existingIdx = pins.findIndex((p) => p.conversationId === convId && p.messageId === messageId);
      if (body.unpin) {
        if (existingIdx >= 0) pins.splice(existingIdx, 1);
      } else if (existingIdx < 0) {
        const convPins = pins.filter((p) => p.conversationId === convId);
        if (convPins.length >= maxPins) {
          sendError(res, 400, 'PIN_LIMIT_REACHED', `الحد الأقصى للرسائل المثبتة هو ${maxPins}.`, requestId);
          return true;
        }
        pins.push({
          conversationId: convId,
          messageId,
          pinnedBy: auth.user.id,
          pinnedAt: new Date().toISOString(),
          expiresAt: body.durationHours ? new Date(Date.now() + Number(body.durationHours) * 3600_000).toISOString() : null,
        });
      }
      db.markDirty('message_pins');
      await db.commit();
      wsHub.broadcastToConversation(convId, 'message:pinned', { conversationId: convId, messageId, unpin: Boolean(body.unpin) });
      sendJson(res, 200, { ok: true });
      return true;
    }

    if (action === 'star') {
      const stars = db.list('starred_messages');
      const idx = stars.findIndex((s) => s.userId === auth.user.id && s.messageId === messageId);
      if (body.unstar) {
        if (idx >= 0) stars.splice(idx, 1);
      } else if (idx < 0) {
        stars.push({ userId: auth.user.id, messageId, conversationId: convId, createdAt: new Date().toISOString() });
      }
      db.markDirty('starred_messages');
      await db.commit();
      sendJson(res, 200, { ok: true });
      return true;
    }

    if (action === 'read') {
      const seq = Number(body.sequenceNumber || 0);
      mem.lastReadSeq = Math.max(mem.lastReadSeq || 0, seq);
      db.markDirty('conversation_members');
      await db.commit();
      const privacy = db.list('privacy_settings').find((p) => p.userId === auth.user.id);
      if (!privacy || privacy.readReceipts !== false) {
        wsHub.broadcastToConversation(convId, 'message:read', { conversationId: convId, userId: auth.user.id, lastReadSeq: mem.lastReadSeq }, auth.user.id);
      }
      sendJson(res, 200, { ok: true, lastReadSeq: mem.lastReadSeq });
      return true;
    }
  }

  // Starred messages & global search
  if (method === 'GET' && pathname === '/v1/messages/starred') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const stars = db.list('starred_messages').filter((s) => s.userId === auth.user.id);
    const items = stars.map((s) => {
      const msg = db.getMessages(s.conversationId).find((m) => m.id === s.messageId);
      return msg ? { ...s, message: msg } : null;
    }).filter(Boolean);
    sendJson(res, 200, { starred: items });
    return true;
  }

  if (method === 'GET' && pathname === '/v1/search') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const q = sanitizeString(url.searchParams.get('q') || '', 80).toLowerCase();
    if (q.length < 2) { sendJson(res, 200, { users: [], channels: [], groups: [], messages: [] }); return true; }
    const users = db.list('users').filter((u) => u.accountState === 'active' && (u.displayName.toLowerCase().includes(q) || (u.username && u.username.includes(q)))).slice(0, 10).map(publicUser);
    const channels = db.list('channels').filter((c) => c.name.toLowerCase().includes(q) || c.description.toLowerCase().includes(q)).slice(0, 10);
    const myConvIds = new Set(db.list('conversation_members').filter((m) => m.userId === auth.user.id && !m.leftAt).map((m) => m.conversationId));
    const groups = db.list('conversations').filter((c) => c.type === 'group' && myConvIds.has(c.id) && c.title.toLowerCase().includes(q)).slice(0, 10);
    const messages = [];
    for (const cid of myConvIds) {
      for (const m of db.getMessages(cid)) {
        if (!m.encrypted && !m.deletedAt && String(m.payload?.text || '').toLowerCase().includes(q)) {
          messages.push({ conversationId: cid, messageId: m.id, snippet: String(m.payload.text).slice(0, 120), createdAt: m.createdAt });
          if (messages.length >= 25) break;
        }
      }
      if (messages.length >= 25) break;
    }
    sendJson(res, 200, { users, channels, groups, messages });
    return true;
  }

  return false;
}
