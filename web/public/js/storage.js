import { BitAcademicCalendar } from './domain/bitCalendar.js';
import { defaultSettings, validateSettings } from './domain/eventRules.js';

const DB_NAME = 'qingke-bit-web';
const DB_VERSION = 1;
const STORE_KV = 'kv';
const LS_FALLBACK_PREFIX = 'qingke_bit_';

function openDb() {
  if (!globalThis.indexedDB) return Promise.resolve(null);
  return new Promise((resolve) => {
    const req = indexedDB.open(DB_NAME, DB_VERSION);
    req.onupgradeneeded = () => {
      const db = req.result;
      if (!db.objectStoreNames.contains(STORE_KV)) {
        db.createObjectStore(STORE_KV);
      }
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => resolve(null);
  });
}

async function kvGet(key) {
  const db = await openDb();
  if (db) {
    return new Promise((resolve) => {
      const tx = db.transaction(STORE_KV, 'readonly');
      const req = tx.objectStore(STORE_KV).get(key);
      req.onsuccess = () => resolve(req.result ?? null);
      req.onerror = () => resolve(null);
    });
  }
  try {
    const raw = localStorage.getItem(LS_FALLBACK_PREFIX + key);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

async function kvSet(key, value) {
  const db = await openDb();
  if (db) {
    return new Promise((resolve) => {
      const tx = db.transaction(STORE_KV, 'readwrite');
      tx.objectStore(STORE_KV).put(value, key);
      tx.oncomplete = () => resolve(true);
      tx.onerror = () => resolve(false);
    });
  }
  try {
    localStorage.setItem(LS_FALLBACK_PREFIX + key, JSON.stringify(value));
    return true;
  } catch {
    return false;
  }
}

const KEYS = {
  SETTINGS: 'settings',
  TIMETABLES: 'timetables_by_semester',
  EVENTS: 'personal_events',
  DEADLINES: 'deadlines',
  INBOX: 'message_inbox',
  AI_CONFIG: 'ai_config',
  REMINDER_RECEIPTS: 'reminder_receipts',
  REFRESH_STATUS: 'refresh_status',
  SYNC_META: 'bit_sync_meta',
};

export const AppStorage = {
  async loadAll() {
    const [
      rawSettings,
      timetablesBySemester,
      events,
      deadlines,
      inbox,
      aiConfig,
      receipts,
      refreshStatus,
      syncMeta,
    ] = await Promise.all([
      kvGet(KEYS.SETTINGS),
      kvGet(KEYS.TIMETABLES),
      kvGet(KEYS.EVENTS),
      kvGet(KEYS.DEADLINES),
      kvGet(KEYS.INBOX),
      kvGet(KEYS.AI_CONFIG),
      kvGet(KEYS.REMINDER_RECEIPTS),
      kvGet(KEYS.REFRESH_STATUS),
      kvGet(KEYS.SYNC_META),
    ]);

    const settings = { ...defaultSettings(), ...(rawSettings || {}) };
    if (validateSettings(settings) !== null) {
      Object.assign(settings, defaultSettings());
    }

    return {
      settings,
      timetablesBySemester: timetablesBySemester || {},
      events: Array.isArray(events) ? events : [],
      deadlines: Array.isArray(deadlines) ? deadlines : [],
      inbox: inbox && Array.isArray(inbox.batches) && Array.isArray(inbox.drafts)
        ? inbox
        : { batches: [], drafts: [] },
      aiConfig: {
        apiKey: aiConfig?.apiKey || '',
        defaultDuration: Number.isInteger(aiConfig?.defaultDuration) ? aiConfig.defaultDuration : 45,
        relayUrl: aiConfig?.relayUrl || '',
      },
      receipts: receipts && typeof receipts === 'object' ? receipts : {},
      refreshStatus: refreshStatus || { semesterId: '', outcome: 'NEVER', attemptedAt: null, succeededAt: null },
      syncMeta: syncMeta || { savedAccount: '', route: 'AUTO' },
    };
  },

  saveSettings: (settings) => kvSet(KEYS.SETTINGS, settings),
  saveTimetables: (map) => kvSet(KEYS.TIMETABLES, map),
  saveEvents: (events) => kvSet(KEYS.EVENTS, events),
  saveDeadlines: (deadlines) => kvSet(KEYS.DEADLINES, deadlines),
  saveInbox: (inbox) => kvSet(KEYS.INBOX, inbox),
  saveAiConfig: (cfg) => kvSet(KEYS.AI_CONFIG, cfg),
  saveReceipts: (receipts) => kvSet(KEYS.REMINDER_RECEIPTS, receipts),
  saveRefreshStatus: (status) => kvSet(KEYS.REFRESH_STATUS, status),
  saveSyncMeta: (meta) => kvSet(KEYS.SYNC_META, meta),

  activeSemester(settings) {
    return BitAcademicCalendar.buildSemester(settings.academicYear, settings.term, settings.weekOneMonday);
  },

  activeTimetable(state) {
    const sem = this.activeSemester(state.settings);
    const saved = state.timetablesBySemester[sem.id];
    if (!saved) return null;
    return {
      ...saved,
      semester: sem,
    };
  },

  exportBackup(state) {
    return JSON.stringify(
      {
        app: 'qingke-bit-web',
        schema: 1,
        exportedAt: new Date().toISOString(),
        settings: state.settings,
        timetablesBySemester: state.timetablesBySemester,
        events: state.events,
        deadlines: state.deadlines,
        inbox: state.inbox,
      },
      null,
      2
    );
  },

  parseBackup(rawJson) {
    const obj = JSON.parse(rawJson);
    if (!obj || obj.app !== 'qingke-bit-web' || !obj.settings) {
      throw new Error('备份文件格式不受支持');
    }
    const settings = { ...defaultSettings(), ...obj.settings };
    if (validateSettings(settings) !== null) throw new Error('备份中的学期设置无效');
    return {
      settings,
      timetablesBySemester: obj.timetablesBySemester && typeof obj.timetablesBySemester === 'object' ? obj.timetablesBySemester : {},
      events: Array.isArray(obj.events) ? obj.events : [],
      deadlines: Array.isArray(obj.deadlines) ? obj.deadlines : [],
      inbox: obj.inbox && Array.isArray(obj.inbox.batches) && Array.isArray(obj.inbox.drafts)
        ? obj.inbox
        : { batches: [], drafts: [] },
    };
  },
};
