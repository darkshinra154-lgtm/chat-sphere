import { matchRoute, publicUser, readJsonBody, requireAuth, sendError, sendJson } from '../httpUtils.mjs';
import { generateToken, logAudit, sanitizeString, sha256 } from '../security.mjs';

export async function handleSocialRoutes({ req, res, pathname, method, db, config, wsHub, requestId }) {
  // ===== GROUPS =====
  if (method === 'POST' && pathname === '/v1/groups') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const title = sanitizeString(body.title, 100);
    if (!title) { sendError(res, 400, 'TITLE_REQUIRED', 'اسم المجموعة مطلوب.', requestId); return true; }

    const conv = {
      id: db.newId('grp'),
      type: 'group',
      title,
      description: sanitizeString(body.description || '', 400),
      avatarMediaId: null,
      createdBy: auth.user.id,
      createdAt: new Date().toISOString(),
      lastActivityAt: new Date().toISOString(),
      conversationState: 'active',
      encryptionMode: db.isFlagEnabled('e2ee_enabled') ? 'e2ee' : 'tls_only',
      disappearingHours: Number(body.disappearingHours || 0),
    };
    const maxMembers = db.getFlags().groups_max_members?.config?.maxMembers || 1024;
    const group = {
      conversationId: conv.id,
      ownerUserId: auth.user.id,
      inviteEnabled: true,
      joinApprovalRequired: Boolean(body.joinApprovalRequired),
      memberLimit: maxMembers,
      createdAt: conv.createdAt,
    };
    db.list('conversations').push(conv);
    db.list('groups').push(group);
    db.list('conversation_members').push({
      conversationId: conv.id,
      userId: auth.user.id,
      role: 'owner',
      joinedAt: conv.createdAt,
      leftAt: null,
      lastReadSeq: 0,
      listIds: [],
    });
    const memberIds = Array.isArray(body.memberIds) ? body.memberIds.map(String) : [];
    for (const mid of new Set(memberIds)) {
      if (mid !== auth.user.id && db.list('users').some((u) => u.id === mid && u.accountState === 'active')) {
        db.list('conversation_members').push({
          conversationId: conv.id,
          userId: mid,
          role: 'member',
          joinedAt: conv.createdAt,
          leftAt: null,
          lastReadSeq: 0,
          listIds: [],
        });
      }
    }
    db.list('conversation_permissions').push(
      { conversationId: conv.id, permissionKey: 'send_messages', policyValue: body.adminsOnlySend ? 'admins_only' : 'everyone', updatedBy: auth.user.id, updatedAt: conv.createdAt },
      { conversationId: conv.id, permissionKey: 'edit_info', policyValue: 'admins_only', updatedBy: auth.user.id, updatedAt: conv.createdAt },
      { conversationId: conv.id, permissionKey: 'mention_all', policyValue: 'admins_only', updatedBy: auth.user.id, updatedAt: conv.createdAt },
    );
    db.markDirty('conversations');
    db.markDirty('groups');
    db.markDirty('conversation_members');
    db.markDirty('conversation_permissions');
    await db.commit();

    wsHub.broadcastToConversation(conv.id, 'conversation:created', { conversation: conv });
    sendJson(res, 201, { group: { ...conv, meta: group } });
    return true;
  }

  const grpPerms = matchRoute('/v1/groups/:groupId/permissions', pathname);
  if (method === 'PATCH' && grpPerms) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const mem = db.list('conversation_members').find((m) => m.conversationId === grpPerms.groupId && m.userId === auth.user.id && !m.leftAt);
    if (!mem || !['owner', 'admin'].includes(mem.role)) {
      sendError(res, 403, 'FORBIDDEN', 'تعديل صلاحيات المجموعة للمسؤولين فقط.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const list = db.list('conversation_permissions');
    for (const [k, v] of Object.entries(body)) {
      if (!['send_messages', 'edit_info', 'add_members', 'create_invites', 'mention_all'].includes(k)) continue;
      const existing = list.find((p) => p.conversationId === grpPerms.groupId && p.permissionKey === k);
      if (existing) {
        existing.policyValue = String(v);
        existing.updatedBy = auth.user.id;
        existing.updatedAt = new Date().toISOString();
      } else {
        list.push({ conversationId: grpPerms.groupId, permissionKey: k, policyValue: String(v), updatedBy: auth.user.id, updatedAt: new Date().toISOString() });
      }
    }
    db.markDirty('conversation_permissions');
    await db.commit();
    wsHub.broadcastToConversation(grpPerms.groupId, 'group:permissions_updated', { groupId: grpPerms.groupId, changes: body });
    sendJson(res, 200, { ok: true, permissions: list.filter((p) => p.conversationId === grpPerms.groupId) });
    return true;
  }

  // Group Invite Link
  const grpInv = matchRoute('/v1/groups/:groupId/invites', pathname);
  if (method === 'POST' && grpInv) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const mem = db.list('conversation_members').find((m) => m.conversationId === grpInv.groupId && m.userId === auth.user.id && !m.leftAt);
    if (!mem || !['owner', 'admin', 'moderator'].includes(mem.role)) {
      sendError(res, 403, 'FORBIDDEN', 'غير مصرح بإنشاء رابط دعوة.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const rawCode = generateToken(16);
    const invite = {
      id: db.newId('ginv'),
      groupId: grpInv.groupId,
      tokenHash: sha256(rawCode),
      createdBy: auth.user.id,
      maxUses: Number(body.maxUses || 100),
      usesCount: 0,
      expiresAt: new Date(Date.now() + Number(body.expiresHours || 168) * 3600_000).toISOString(),
      revokedAt: null,
    };
    db.list('group_invites').push(invite);
    db.markDirty('group_invites');
    await db.commit();
    sendJson(res, 201, { inviteUrl: `${config.publicBaseUrl}/join/${rawCode}`, code: rawCode, expiresAt: invite.expiresAt });
    return true;
  }

  // Group Polls
  const grpPolls = matchRoute('/v1/groups/:groupId/polls', pathname);
  if (method === 'POST' && grpPolls) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const mem = db.list('conversation_members').find((m) => m.conversationId === grpPolls.groupId && m.userId === auth.user.id && !m.leftAt);
    if (!mem) { sendError(res, 403, 'FORBIDDEN', 'لست عضوًا في المجموعة.', requestId); return true; }
    const body = await readJsonBody(req);
    const options = (Array.isArray(body.options) ? body.options : []).map((o, i) => ({
      id: `opt_${i + 1}`,
      text: sanitizeString(String(o), 120),
      votes: [],
    })).filter((o) => o.text);
    if (!body.question || options.length < 2) {
      sendError(res, 400, 'INVALID_POLL', 'يجب إدخال سؤال وخيارين على الأقل.', requestId);
      return true;
    }
    const poll = {
      id: db.newId('pol'),
      conversationId: grpPolls.groupId,
      question: sanitizeString(body.question, 200),
      allowsMultiple: Boolean(body.allowsMultiple),
      anonymous: Boolean(body.anonymous),
      options,
      closesAt: body.closesAt || null,
      createdBy: auth.user.id,
      createdAt: new Date().toISOString(),
    };
    db.list('polls').push(poll);
    db.markDirty('polls');
    await db.commit();
    wsHub.broadcastToConversation(grpPolls.groupId, 'group:poll_updated', { poll });
    sendJson(res, 201, { poll });
    return true;
  }

  const pollVote = matchRoute('/v1/polls/:pollId/vote', pathname);
  if (method === 'POST' && pollVote) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const poll = db.list('polls').find((p) => p.id === pollVote.pollId);
    if (!poll) { sendError(res, 404, 'POLL_NOT_FOUND', 'الاستطلاع غير موجود.', requestId); return true; }
    const mem = db.list('conversation_members').find((m) => m.conversationId === poll.conversationId && m.userId === auth.user.id && !m.leftAt);
    if (!mem) { sendError(res, 403, 'FORBIDDEN', 'غير مصرح بالتصويت.', requestId); return true; }
    const body = await readJsonBody(req);
    const voterRef = poll.anonymous ? sha256(`${poll.id}:${auth.user.id}`).slice(0, 16) : auth.user.id;
    const chosen = Array.isArray(body.optionIds) ? body.optionIds.map(String) : [String(body.optionId || '')];

    for (const opt of poll.options) {
      if (!poll.allowsMultiple) {
        opt.votes = opt.votes.filter((v) => v !== voterRef);
      }
      if (chosen.includes(opt.id) && !opt.votes.includes(voterRef)) {
        opt.votes.push(voterRef);
      }
    }
    db.markDirty('polls');
    await db.commit();
    wsHub.broadcastToConversation(poll.conversationId, 'group:poll_updated', { poll });
    sendJson(res, 200, { poll });
    return true;
  }

  // ===== COMMUNITIES =====
  if (method === 'GET' && pathname === '/v1/communities') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const list = db.list('communities').map((c) => ({
      ...c,
      memberCount: db.list('community_members').filter((m) => m.communityId === c.id && !m.leftAt).length,
      groupCount: db.list('community_groups').filter((g) => g.communityId === c.id).length,
      joined: db.list('community_members').some((m) => m.communityId === c.id && m.userId === auth.user.id && !m.leftAt),
    }));
    sendJson(res, 200, { communities: list });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/communities') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    if (!db.isFlagEnabled('communities_module')) { sendError(res, 403, 'FEATURE_DISABLED', 'وحدة المجتمعات معطلة حاليًا.', requestId); return true; }
    const body = await readJsonBody(req);
    const name = sanitizeString(body.name, 100);
    if (!name) { sendError(res, 400, 'NAME_REQUIRED', 'اسم المجتمع مطلوب.', requestId); return true; }
    const community = {
      id: db.newId('com'),
      name,
      description: sanitizeString(body.description || '', 500),
      ownerUserId: auth.user.id,
      announcements: [],
      createdAt: new Date().toISOString(),
      state: 'active',
    };
    db.list('communities').push(community);
    db.list('community_members').push({ communityId: community.id, userId: auth.user.id, role: 'owner', joinedAt: community.createdAt, leftAt: null });
    db.markDirty('communities');
    db.markDirty('community_members');
    await db.commit();
    sendJson(res, 201, { community });
    return true;
  }

  const comAnnounce = matchRoute('/v1/communities/:communityId/announcements', pathname);
  if (method === 'POST' && comAnnounce) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const com = db.list('communities').find((c) => c.id === comAnnounce.communityId);
    if (!com) { sendError(res, 404, 'COMMUNITY_NOT_FOUND', 'المجتمع غير موجود.', requestId); return true; }
    const mem = db.list('community_members').find((m) => m.communityId === com.id && m.userId === auth.user.id && !m.leftAt);
    if (!mem || !['owner', 'admin', 'moderator'].includes(mem.role)) {
      sendError(res, 403, 'FORBIDDEN', 'نشر الإعلانات للمشرفين فقط.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const announcement = {
      id: db.newId('ann'),
      authorUserId: auth.user.id,
      text: sanitizeString(body.text || '', 2000),
      createdAt: new Date().toISOString(),
    };
    com.announcements.push(announcement);
    db.markDirty('communities');
    await db.commit();
    sendJson(res, 201, { announcement });
    return true;
  }

  // ===== CHANNELS =====
  if (method === 'GET' && pathname === '/v1/channels/discover') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const followers = db.list('channel_followers');
    const updates = db.list('channel_updates');
    const channels = db.list('channels').map((ch) => ({
      ...ch,
      followerCount: followers.filter((f) => f.channelId === ch.id).length,
      following: followers.some((f) => f.channelId === ch.id && f.userId === auth.user.id),
      latestUpdate: updates.filter((u) => u.channelId === ch.id && !u.deletedAt).slice(-1)[0] || null,
    }));
    sendJson(res, 200, { channels });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/channels') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    if (!db.isFlagEnabled('channels_module')) { sendError(res, 403, 'FEATURE_DISABLED', 'وحدة القنوات معطلة حاليًا.', requestId); return true; }
    const body = await readJsonBody(req);
    const name = sanitizeString(body.name, 100);
    if (!name) { sendError(res, 400, 'NAME_REQUIRED', 'اسم القناة مطلوب.', requestId); return true; }
    const channel = {
      id: db.newId('chn'),
      ownerUserId: auth.user.id,
      name,
      category: sanitizeString(body.category || 'general', 40),
      description: sanitizeString(body.description || '', 500),
      verified: false, // Never fake verification badge
      createdAt: new Date().toISOString(),
    };
    db.list('channels').push(channel);
    db.list('channel_followers').push({ channelId: channel.id, userId: auth.user.id, followedAt: channel.createdAt, mutedUntil: null });
    db.markDirty('channels');
    db.markDirty('channel_followers');
    await db.commit();
    sendJson(res, 201, { channel });
    return true;
  }

  const chFollow = matchRoute('/v1/channels/:channelId/follow', pathname);
  if (chFollow && (method === 'POST' || method === 'DELETE')) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const followers = db.list('channel_followers');
    const idx = followers.findIndex((f) => f.channelId === chFollow.channelId && f.userId === auth.user.id);
    if (method === 'POST' && idx < 0) {
      followers.push({ channelId: chFollow.channelId, userId: auth.user.id, followedAt: new Date().toISOString(), mutedUntil: null });
      db.markDirty('channel_followers');
      await db.commit();
    } else if (method === 'DELETE' && idx >= 0) {
      followers.splice(idx, 1);
      db.markDirty('channel_followers');
      await db.commit();
    }
    sendJson(res, 200, { ok: true, following: method === 'POST' });
    return true;
  }

  const chUpdates = matchRoute('/v1/channels/:channelId/updates', pathname);
  if (chUpdates && method === 'POST') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const ch = db.list('channels').find((c) => c.id === chUpdates.channelId);
    if (!ch || ch.ownerUserId !== auth.user.id) {
      sendError(res, 403, 'FORBIDDEN', 'النشر في القناة متاح لمسؤول القناة فقط.', requestId);
      return true;
    }
    const body = await readJsonBody(req);
    const update = {
      id: db.newId('upd'),
      channelId: ch.id,
      text: sanitizeString(body.text || '', 4000),
      mediaId: body.mediaId || null,
      createdAt: new Date().toISOString(),
      editedAt: null,
      deletedAt: null,
      reactions: {},
    };
    db.list('channel_updates').push(update);
    db.markDirty('channel_updates');
    await db.commit();
    sendJson(res, 201, { update });
    return true;
  }

  // ===== STATUS (24h expiry) =====
  if (method === 'GET' && pathname === '/v1/status/feed') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const now = Date.now();
    const views = db.list('status_views');
    const items = db.list('statuses')
      .filter((s) => !s.deletedAt && new Date(s.expiresAt).getTime() > now)
      .filter((s) => {
        if (s.ownerUserId === auth.user.id) return true;
        if (s.audienceType === 'only') return s.allowedUserIds?.includes(auth.user.id);
        if (s.audienceType === 'except') return !s.excludedUserIds?.includes(auth.user.id);
        return true;
      })
      .map((s) => {
        const owner = db.list('users').find((u) => u.id === s.ownerUserId);
        return {
          ...s,
          owner: owner ? publicUser(owner) : null,
          viewed: views.some((v) => v.statusId === s.id && v.viewerUserId === auth.user.id),
          // Respect privacy: only owner sees viewer count
          viewCount: s.ownerUserId === auth.user.id ? views.filter((v) => v.statusId === s.id).length : null,
        };
      });
    sendJson(res, 200, { statuses: items });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/status') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    if (!db.isFlagEnabled('status_module')) { sendError(res, 403, 'FEATURE_DISABLED', 'ميزة الحالة معطلة حاليًا.', requestId); return true; }
    const body = await readJsonBody(req);
    const hours = db.getFlags().status_module?.config?.expiryHours || 24;
    const status = {
      id: db.newId('sts'),
      ownerUserId: auth.user.id,
      type: sanitizeString(body.type || 'text', 20),
      text: sanitizeString(body.text || '', 700),
      backgroundColor: sanitizeString(body.backgroundColor || '#0E4D5C', 16),
      mediaId: body.mediaId || null,
      audienceType: ['contacts', 'except', 'only'].includes(body.audienceType) ? body.audienceType : 'contacts',
      allowedUserIds: Array.isArray(body.allowedUserIds) ? body.allowedUserIds.map(String) : [],
      excludedUserIds: Array.isArray(body.excludedUserIds) ? body.excludedUserIds.map(String) : [],
      createdAt: new Date().toISOString(),
      expiresAt: new Date(Date.now() + hours * 3600_000).toISOString(),
      deletedAt: null,
    };
    db.list('statuses').push(status);
    db.markDirty('statuses');
    await db.commit();
    sendJson(res, 201, { status });
    return true;
  }

  const stsView = matchRoute('/v1/status/:statusId/views', pathname);
  if (method === 'POST' && stsView) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    if (!db.list('status_views').some((v) => v.statusId === stsView.statusId && v.viewerUserId === auth.user.id)) {
      db.list('status_views').push({ statusId: stsView.statusId, viewerUserId: auth.user.id, viewedAt: new Date().toISOString() });
      db.markDirty('status_views');
      await db.commit();
    }
    sendJson(res, 200, { ok: true });
    return true;
  }

  // ===== EVENTS & RSVP =====
  if (method === 'GET' && pathname === '/v1/events') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const rsvps = db.list('event_rsvps');
    const events = db.list('events').map((ev) => ({
      ...ev,
      myRsvp: rsvps.find((r) => r.eventId === ev.id && r.userId === auth.user.id)?.response || null,
      goingCount: rsvps.filter((r) => r.eventId === ev.id && r.response === 'going').length,
      maybeCount: rsvps.filter((r) => r.eventId === ev.id && r.response === 'maybe').length,
    }));
    sendJson(res, 200, { events });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/events') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const title = sanitizeString(body.title, 140);
    if (!title || !body.startsAtUtc) {
      sendError(res, 400, 'INVALID_EVENT', 'عنوان الحدث ووقت البداية مطلوبان.', requestId);
      return true;
    }
    const ev = {
      id: db.newId('evt'),
      organizerUserId: auth.user.id,
      conversationId: body.conversationId || null,
      title,
      description: sanitizeString(body.description || '', 1000),
      startsAtUtc: String(body.startsAtUtc),
      endsAtUtc: body.endsAtUtc ? String(body.endsAtUtc) : null,
      timezone: sanitizeString(body.timezone || 'UTC', 60),
      mode: body.mode === 'virtual' ? 'virtual' : 'in_person',
      location: sanitizeString(body.location || '', 250),
      allowPlusOne: Boolean(body.allowPlusOne),
      capacity: body.capacity ? Number(body.capacity) : null,
      guestLinkCode: generateToken(12),
      status: 'scheduled',
      createdAt: new Date().toISOString(),
    };
    db.list('events').push(ev);
    db.markDirty('events');
    await db.commit();
    sendJson(res, 201, { event: ev });
    return true;
  }

  const evRsvp = matchRoute('/v1/events/:eventId/rsvp', pathname);
  if (method === 'POST' && evRsvp) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const response = ['going', 'maybe', 'not_going'].includes(body.response) ? body.response : 'going';
    const rsvps = db.list('event_rsvps');
    const existing = rsvps.find((r) => r.eventId === evRsvp.eventId && r.userId === auth.user.id);
    if (existing) {
      existing.response = response;
      existing.plusOneCount = Number(body.plusOneCount || 0);
      existing.updatedAt = new Date().toISOString();
    } else {
      rsvps.push({
        eventId: evRsvp.eventId,
        userId: auth.user.id,
        response,
        plusOneCount: Number(body.plusOneCount || 0),
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
      });
    }
    db.markDirty('event_rsvps');
    await db.commit();
    sendJson(res, 200, { ok: true, response });
    return true;
  }

  // ===== CALLS & GUEST LINKS =====
  if (method === 'GET' && pathname === '/v1/calls/history') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const myCallIds = new Set(db.list('call_participants').filter((p) => p.userId === auth.user.id).map((p) => p.callId));
    const calls = db.list('calls').filter((c) => c.hostUserId === auth.user.id || myCallIds.has(c.id)).slice(-50).reverse();
    sendJson(res, 200, { calls });
    return true;
  }

  if (method === 'POST' && pathname === '/v1/calls') {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const body = await readJsonBody(req);
    const call = {
      id: db.newId('cal'),
      conversationId: body.conversationId || null,
      hostUserId: auth.user.id,
      callType: body.callType === 'video' ? 'video' : 'audio',
      title: sanitizeString(body.title || 'مكالمة ديجيتال', 100),
      startedAt: new Date().toISOString(),
      endedAt: null,
      state: 'active',
    };
    db.list('calls').push(call);
    db.list('call_participants').push({
      callId: call.id,
      userId: auth.user.id,
      role: 'host',
      approvalState: 'approved',
      joinedAt: call.startedAt,
      leftAt: null,
    });
    const guestCode = generateToken(16);
    const link = {
      id: db.newId('clk'),
      callId: call.id,
      tokenHash: sha256(guestCode),
      requireApproval: true,
      expiresAt: new Date(Date.now() + 24 * 3600_000).toISOString(),
      revokedAt: null,
    };
    db.list('call_links').push(link);
    db.markDirty('calls');
    db.markDirty('call_participants');
    db.markDirty('call_links');
    logAudit(db, { actorUserId: auth.user.id, action: 'call.created', targetType: 'call', targetId: call.id, requestId });
    await db.commit();

    sendJson(res, 201, {
      call,
      guestJoinUrl: `${config.publicBaseUrl}/call/${guestCode}`,
      iceServers: [
        ...config.stunUrls.map((u) => ({ urls: u })),
        ...(config.turnUrls.length ? [{ urls: config.turnUrls, username: config.turnUsername, credential: config.turnCredential }] : []),
      ],
    });
    return true;
  }

  const callEnd = matchRoute('/v1/calls/:callId/end', pathname);
  if (method === 'POST' && callEnd) {
    const auth = requireAuth(req, db, config);
    if (!auth) { sendError(res, 401, 'UNAUTHORIZED', 'يرجى تسجيل الدخول.', requestId); return true; }
    const call = db.list('calls').find((c) => c.id === callEnd.callId);
    if (!call || call.hostUserId !== auth.user.id) {
      sendError(res, 403, 'FORBIDDEN', 'إنهاء المكالمة متاح للمضيف فقط.', requestId);
      return true;
    }
    call.state = 'ended';
    call.endedAt = new Date().toISOString();
    for (const l of db.list('call_links')) {
      if (l.callId === call.id) l.revokedAt = call.endedAt;
    }
    db.markDirty('calls');
    db.markDirty('call_links');
    await db.commit();
    sendJson(res, 200, { ok: true, call });
    return true;
  }

  return false;
}
