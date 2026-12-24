import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

export const SCHEMA_VERSION = 1;

const DEFAULT_FEATURE_FLAGS = {
  auth_email_brevo: { enabled: true, config: { otpLength: 6, resendCooldownSec: 60 }, description: 'التسجيل والتحقق عبر البريد الإلكتروني باستخدام Brevo API' },
  auth_google_oauth: { enabled: true, config: {}, description: 'تسجيل الدخول الأصلي باستخدام Google OAuth' },
  multi_device_linking: { enabled: true, config: { maxDevices: 5 }, description: 'ربط عدة أجهزة ومزامنة الحساب' },
  message_edit_window_min: { enabled: true, config: { minutes: 15 }, description: 'تعديل الرسائل النصية ضمن نافذة زمنية' },
  disappearing_messages: { enabled: true, config: { optionsHours: [24, 168, 2160] }, description: 'الرسائل المختفية تلقائيًا' },
  view_once_media: { enabled: true, config: {}, description: 'وسائط العرض لمرة واحدة' },
  pinned_messages_limit: { enabled: true, config: { maxPinned: 3 }, description: 'تثبيت الرسائل داخل المحادثة' },
  media_max_mb: { enabled: true, config: { maxMb: 100, hdAllowed: true }, description: 'الحد الأقصى لرفع الملفات والوسائط' },
  video_notes: { enabled: true, config: { maxSeconds: 60 }, description: 'رسائل الفيديو الدائرية' },
  voice_transcription: { enabled: true, config: { provider: 'device_or_opt_in' }, description: 'التفريغ النصي للرسائل الصوتية' },
  groups_max_members: { enabled: true, config: { maxMembers: 1024 }, description: 'سقف عدد أعضاء المجموعة' },
  group_polls: { enabled: true, config: { allowAnonymous: true }, description: 'استطلاعات الرأي داخل المجموعات' },
  communities_module: { enabled: true, config: { maxSubGroups: 50 }, description: 'المجتمعات والمجموعات الفرعية والإعلانات' },
  status_module: { enabled: true, config: { expiryHours: 24 }, description: 'الحالات المؤقتة لمدة 24 ساعة' },
  channels_module: { enabled: true, config: {}, description: 'قنوات البث والدليل والاكتشاف' },
  promoted_channels: { enabled: false, config: {}, description: 'قنوات مروجة في تبويب التحديثات' },
  events_module: { enabled: true, config: {}, description: 'الأحداث وتأكيد الحضور RSVP وروابط الضيوف' },
  calls_webrtc: { enabled: true, config: { requireTurnForRelay: true }, description: 'المكالمات الصوتية والمرئية عبر WebRTC' },
  call_guest_links: { enabled: true, config: { requireHostApproval: true }, description: 'روابط انضمام الضيوف للمكالمات مع قاعة انتظار' },
  screen_sharing: { enabled: true, config: {}, description: 'مشاركة الشاشة أثناء المكالمات' },
  e2ee_enabled: { enabled: true, config: { protocol: 'ECDH-P256+HKDF-SHA256+AES-256-GCM' }, description: 'التشفير الطرفي للمحادثات الخاصة' },
  encrypted_backups: { enabled: true, config: {}, description: 'النسخ الاحتياطي المشفر بمفتاح استرداد' },
  strict_protect_mode: { enabled: true, config: {}, description: 'وضع الحماية الصارمة وإسكات المجهولين' },
  scam_alerts: { enabled: true, config: {}, description: 'تنبيهات الاحتيال المحلية على الجهاز' },
  business_tools: { enabled: true, config: { maxQuickReplies: 50, maxCatalogImages: 10 }, description: 'أدوات الأعمال والكتالوج والسلة والردود السريعة' },
  business_cloud_api: { enabled: false, config: { requiresMetaAccount: true }, description: 'تكامل WhatsApp Business Cloud API الرسمي' },
  parental_controls: { enabled: true, config: {}, description: 'الحسابات المدارة عائليًا والرقابة الأبوية' },
  interop_bridge: { enabled: false, config: { optInOnly: true }, description: 'التشغيل البيني الاختياري مع تطبيقات خارجية' },
  ai_assistant_opt_in: { enabled: false, config: { requireExplicitConsent: true }, description: 'المساعد الذكي الاختياري والترجمة السحابية' },
  min_supported_app_version: { enabled: true, config: { versionCode: 1, versionName: '1.0.0' }, description: 'أدنى إصدار مدعوم من تطبيق Android' },
};

const COLLECTIONS = [
  'meta',
  'users',
  'user_identities',
  'auth_challenges',
  'sessions',
  'devices',
  'user_keys',
  'contacts',
  'blocks',
  'reports',
  'conversations',
  'conversation_members',
  'conversation_permissions',
  'custom_lists',
  'message_receipts',
  'message_reactions',
  'message_pins',
  'starred_messages',
  'media_objects',
  'polls',
  'groups',
  'group_invites',
  'group_join_requests',
  'group_member_tags',
  'communities',
  'community_members',
  'community_groups',
  'channels',
  'channel_followers',
  'channel_updates',
  'channel_reactions',
  'statuses',
  'status_audiences',
  'status_views',
  'status_reactions',
  'events',
  'event_rsvps',
  'event_reminders',
  'calls',
  'call_participants',
  'call_links',
  'privacy_settings',
  'notification_preferences',
  'business_profiles',
  'catalog_items',
  'carts',
  'quick_replies',
  'business_agents',
  'parental_links',
  'parental_alerts',
  'interop_connections',
  'encrypted_backups',
  'audit_events',
  'feature_flags',
  'app_releases',
];

function ensureDir(dir) {
  fs.mkdirSync(dir, { recursive: true });
}

function atomicWriteJson(filePath, data) {
  const dir = path.dirname(filePath);
  ensureDir(dir);
  const tmpPath = `${filePath}.${process.pid}.${crypto.randomBytes(6).toString('hex')}.tmp`;
  fs.writeFileSync(tmpPath, JSON.stringify(data, null, 2), 'utf8');
  fs.renameSync(tmpPath, filePath);
}

function readJsonSafe(filePath, fallback) {
  try {
    if (!fs.existsSync(filePath)) return fallback;
    const raw = fs.readFileSync(filePath, 'utf8');
    return JSON.parse(raw);
  } catch {
    return fallback;
  }
}

export class JsonDatabase {
  constructor(dataDir, backupDir) {
    this.dataDir = path.resolve(dataDir);
    this.backupDir = path.resolve(backupDir);
    this.messagesDir = path.join(this.dataDir, 'messages');
    this.collections = new Map();
    this.messageShards = new Map();
    this.writeQueue = Promise.resolve();
    this.dirty = new Set();
    this.dirtyMessages = new Set();
  }

  init() {
    ensureDir(this.dataDir);
    ensureDir(this.messagesDir);
    ensureDir(this.backupDir);

    for (const name of COLLECTIONS) {
      const filePath = this._collectionPath(name);
      const fallback = name === 'meta' ? { schemaVersion: SCHEMA_VERSION, createdAt: new Date().toISOString(), adminCredentialHash: null } : (name === 'feature_flags' ? {} : []);
      const data = readJsonSafe(filePath, fallback);
      this.collections.set(name, data);
      if (!fs.existsSync(filePath)) {
        atomicWriteJson(filePath, data);
      }
    }

    this._runMigrations();
    this._seedDefaultsIfNeeded();
  }

  _collectionPath(name) {
    if (!COLLECTIONS.includes(name)) {
      throw new Error(`Unknown collection: ${name}`);
    }
    return path.join(this.dataDir, `${name}.json`);
  }

  _messageShardPath(conversationId) {
    const safeId = String(conversationId).replace(/[^a-zA-Z0-9_-]/g, '_');
    const resolved = path.resolve(this.messagesDir, `${safeId}.json`);
    if (!resolved.startsWith(this.messagesDir + path.sep)) {
      throw new Error('Invalid conversation shard path');
    }
    return resolved;
  }

  _runMigrations() {
    const meta = this.collections.get('meta');
    if (!meta.schemaVersion || meta.schemaVersion < SCHEMA_VERSION) {
      meta.schemaVersion = SCHEMA_VERSION;
      meta.migratedAt = new Date().toISOString();
      this.markDirty('meta');
    }
  }

  _seedDefaultsIfNeeded() {
    const flags = this.collections.get('feature_flags');
    let changed = false;
    for (const [key, val] of Object.entries(DEFAULT_FEATURE_FLAGS)) {
      if (!flags[key]) {
        flags[key] = { key, ...val, updatedAt: new Date().toISOString() };
        changed = true;
      }
    }
    if (changed) {
      this.markDirty('feature_flags');
    }
    this.flushSync();
  }

  getMeta() {
    return this.collections.get('meta');
  }

  list(name) {
    const col = this.collections.get(name);
    if (!Array.isArray(col)) throw new Error(`Collection ${name} is not a list`);
    return col;
  }

  getFlags() {
    return this.collections.get('feature_flags');
  }

  isFlagEnabled(key) {
    const flag = this.getFlags()[key];
    return flag ? Boolean(flag.enabled) : false;
  }

  getMessages(conversationId) {
    if (!this.messageShards.has(conversationId)) {
      const data = readJsonSafe(this._messageShardPath(conversationId), []);
      this.messageShards.set(conversationId, Array.isArray(data) ? data : []);
    }
    return this.messageShards.get(conversationId);
  }

  markDirty(name) {
    this.dirty.add(name);
  }

  markMessagesDirty(conversationId) {
    this.dirtyMessages.add(conversationId);
  }

  async commit() {
    const cols = Array.from(this.dirty);
    const shards = Array.from(this.dirtyMessages);
    this.dirty.clear();
    this.dirtyMessages.clear();

    this.writeQueue = this.writeQueue.then(() => {
      for (const name of cols) {
        atomicWriteJson(this._collectionPath(name), this.collections.get(name));
      }
      for (const convId of shards) {
        if (this.messageShards.has(convId)) {
          atomicWriteJson(this._messageShardPath(convId), this.messageShards.get(convId));
        }
      }
    });
    return this.writeQueue;
  }

  flushSync() {
    for (const name of this.dirty) {
      atomicWriteJson(this._collectionPath(name), this.collections.get(name));
    }
    this.dirty.clear();
    for (const convId of this.dirtyMessages) {
      if (this.messageShards.has(convId)) {
        atomicWriteJson(this._messageShardPath(convId), this.messageShards.get(convId));
      }
    }
    this.dirtyMessages.clear();
  }

  createSnapshotBackup(label = 'auto') {
    this.flushSync();
    const stamp = new Date().toISOString().replace(/[:.]/g, '-');
    const safeLabel = String(label).replace(/[^a-zA-Z0-9_-]/g, '');
    const targetDir = path.join(this.backupDir, `snapshot-${safeLabel}-${stamp}`);
    ensureDir(targetDir);
    fs.cpSync(this.dataDir, targetDir, { recursive: true });
    return { path: targetDir, createdAt: new Date().toISOString(), label: safeLabel };
  }

  getStats() {
    let totalMessages = 0;
    try {
      const files = fs.readdirSync(this.messagesDir).filter((f) => f.endsWith('.json'));
      for (const f of files) {
        const arr = readJsonSafe(path.join(this.messagesDir, f), []);
        if (Array.isArray(arr)) totalMessages += arr.length;
      }
    } catch {
      // ignore
    }
    return {
      schemaVersion: this.getMeta().schemaVersion,
      users: this.list('users').length,
      conversations: this.list('conversations').length,
      messages: totalMessages,
      groups: this.list('groups').length,
      communities: this.list('communities').length,
      channels: this.list('channels').length,
      statusesActive: this.list('statuses').filter((s) => !s.deletedAt && new Date(s.expiresAt).getTime() > Date.now()).length,
      events: this.list('events').length,
      calls: this.list('calls').length,
      reportsOpen: this.list('reports').filter((r) => r.status === 'open').length,
      mediaObjects: this.list('media_objects').length,
      appReleases: this.list('app_releases').length,
    };
  }

  runTtlCleanup() {
    const now = Date.now();
    let cleaned = { statuses: 0, challenges: 0, sessions: 0, invites: 0, messages: 0, callLinks: 0 };

    const statuses = this.list('statuses');
    const remainingStatuses = statuses.filter((s) => new Date(s.expiresAt).getTime() > now && !s.deletedAt);
    cleaned.statuses = statuses.length - remainingStatuses.length;
    if (cleaned.statuses > 0) {
      this.collections.set('statuses', remainingStatuses);
      this.markDirty('statuses');
    }

    const challenges = this.list('auth_challenges');
    const remainingChallenges = challenges.filter((c) => new Date(c.expiresAt).getTime() > now && !c.consumedAt);
    cleaned.challenges = challenges.length - remainingChallenges.length;
    if (cleaned.challenges > 0) {
      this.collections.set('auth_challenges', remainingChallenges);
      this.markDirty('auth_challenges');
    }

    const sessions = this.list('sessions');
    const remainingSessions = sessions.filter((s) => !s.revokedAt && new Date(s.expiresAt).getTime() > now);
    cleaned.sessions = sessions.length - remainingSessions.length;
    if (cleaned.sessions > 0) {
      this.collections.set('sessions', remainingSessions);
      this.markDirty('sessions');
    }

    const invites = this.list('group_invites');
    for (const inv of invites) {
      if (!inv.revokedAt && inv.expiresAt && new Date(inv.expiresAt).getTime() <= now) {
        inv.revokedAt = new Date().toISOString();
        cleaned.invites++;
      }
    }
    if (cleaned.invites > 0) this.markDirty('group_invites');

    const callLinks = this.list('call_links');
    for (const link of callLinks) {
      if (!link.revokedAt && link.expiresAt && new Date(link.expiresAt).getTime() <= now) {
        link.revokedAt = new Date().toISOString();
        cleaned.callLinks++;
      }
    }
    if (cleaned.callLinks > 0) this.markDirty('call_links');

    // Clean disappearing messages across loaded conversations
    const conversations = this.list('conversations');
    for (const conv of conversations) {
      const msgs = this.getMessages(conv.id);
      let shardChanged = false;
      for (const m of msgs) {
        if (!m.deletedAt && m.expiresAt && new Date(m.expiresAt).getTime() <= now) {
          m.deletedAt = new Date().toISOString();
          m.ciphertextPayload = null;
          m.payload = null;
          m.expired = true;
          shardChanged = true;
          cleaned.messages++;
        }
      }
      if (shardChanged) this.markMessagesDirty(conv.id);
    }

    if (Object.values(cleaned).some((n) => n > 0)) {
      this.commit();
    }
    return cleaned;
  }

  newId(prefix = 'id') {
    return `${prefix}_${crypto.randomUUID().replace(/-/g, '')}`;
  }
}
