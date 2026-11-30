import { BitAcademicCalendar, nowShanghai, toShanghaiEpochMs } from './domain/bitCalendar.js';
import { expandEventOccurrences, EventRules } from './domain/eventRules.js';

export class WebReminderManager {
  constructor({ getState, onReceiptsChanged, onUiUpdate }) {
    this.getState = getState;
    this.onReceiptsChanged = onReceiptsChanged;
    this.onUiUpdate = onUiUpdate;
    this.audio = null;
    this.ringingKeys = [];
    this.testTimers = [];
    this.timerId = null;
  }

  start() {
    if (this.timerId) return;
    this.tick();
    this.timerId = setInterval(() => this.tick(), 15_000);
    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') this.tick();
    });
  }

  notificationPermission() {
    if (!('Notification' in globalThis)) return 'unsupported';
    return Notification.permission;
  }

  async requestPermission() {
    if (!('Notification' in globalThis)) return 'unsupported';
    try {
      const res = await Notification.requestPermission();
      this.onUiUpdate();
      return res;
    } catch {
      return Notification.permission;
    }
  }

  buildPlan(state) {
    const { settings, events } = state;
    const timetable = state.activeTimetable;
    const plan = [];

    if (settings.remindersEnabled && timetable) {
      const allWeeks = new Set();
      for (const m of timetable.meetings || []) {
        for (const w of m.weeks || []) {
          if (w >= 1 && w <= BitAcademicCalendar.MAX_SUPPORTED_WEEK) allWeeks.add(w);
        }
      }
      for (const w of allWeeks) {
        for (const occ of BitAcademicCalendar.occurrences(timetable, w)) {
          const startMs = toShanghaiEpochMs(occ.start);
          const endMs = toShanghaiEpochMs(occ.end);
          const triggerMs = startMs - settings.reminderMinutes * 60_000;
          plan.push({
            kind: 'course',
            key: `course:${occ.rule.id}:${startMs}:${triggerMs}`,
            title: occ.course.name,
            location: BitAcademicCalendar.compactLocation(occ.rule.location),
            startStr: occ.start,
            startMs,
            endMs,
            triggerMs,
          });
        }
      }
    }

    if (settings.eventRemindersEnabled) {
      for (const ev of events || []) {
        if (!EventRules.isValid(ev)) continue;
        for (const occ of expandEventOccurrences(ev)) {
          const startMs = toShanghaiEpochMs(occ.start);
          const endMs = toShanghaiEpochMs(occ.end);
          const triggerMs = startMs - settings.eventReminderMinutes * 60_000;
          plan.push({
            kind: 'event',
            key: `event:${occ.occurrenceId}:${startMs}:${triggerMs}`,
            title: occ.title,
            location: occ.location || '',
            startStr: occ.start,
            startMs,
            endMs,
            triggerMs,
          });
        }
      }
    }

    return plan.sort((a, b) => a.triggerMs - b.triggerMs || a.key.localeCompare(b.key));
  }

  nextReminder(state, nowMs = Date.now()) {
    const receipts = state.receipts || {};
    const plan = this.buildPlan(state);
    return plan.find((item) => {
      if (receipts[item.key]) return false;
      const expiresMs = Math.min(item.endMs, item.startMs + 300_000);
      return nowMs < expiresMs;
    }) || null;
  }

  isBusyAt(state, nowMs, excludeKey) {
    const sh = nowShanghai(nowMs);
    const nowDt = sh.dateTime;
    const timetable = state.activeTimetable;
    if (timetable) {
      const week = BitAcademicCalendar.weekOf(sh.date, timetable.semester);
      if (week >= 1 && week <= BitAcademicCalendar.MAX_SUPPORTED_WEEK) {
        for (const occ of BitAcademicCalendar.occurrences(timetable, week)) {
          const keyPrefix = `course:${occ.rule.id}:${toShanghaiEpochMs(occ.start)}:`;
          if (excludeKey.startsWith(keyPrefix)) continue;
          if (occ.start <= nowDt && nowDt < occ.end) return true;
        }
      }
    }
    for (const ev of state.events || []) {
      for (const occ of expandEventOccurrences(ev)) {
        const keyPrefix = `event:${occ.occurrenceId}:${toShanghaiEpochMs(occ.start)}:`;
        if (excludeKey.startsWith(keyPrefix)) continue;
        if (occ.start <= nowDt && nowDt < occ.end) return true;
      }
    }
    return false;
  }

  async tick() {
    const state = this.getState();
    if (!state) return;
    const nowMs = Date.now();
    const receipts = { ...(state.receipts || {}) };
    let changed = false;

    const plan = this.buildPlan(state);
    for (const item of plan) {
      if (receipts[item.key]) continue;
      const expiresMs = Math.min(item.endMs, item.startMs + 300_000);
      if (item.triggerMs <= nowMs && nowMs < expiresMs) {
        const busy = this.isBusyAt(state, nowMs, item.key);
        receipts[item.key] = { state: busy ? 'NOTIFIED' : 'RINGING', triggerMs: item.triggerMs };
        changed = true;
        this.#notify(item.title, `${item.startStr.slice(11)} ${item.location}`.trim(), busy);
        if (!busy) {
          this.#startRinging(item.key, item.title);
        }
      }
    }

    if (changed) {
      await this.onReceiptsChanged(receipts);
    }
  }

  triggerTest(delaySeconds = 0) {
    const fire = () => {
      const key = `test:${Date.now()}`;
      this.#notify('轻课试响提醒', '点击页面中的“停止响铃”结束提示音', false);
      this.#startRinging(key, '试响提醒');
    };
    if (delaySeconds <= 0) {
      fire();
      return;
    }
    const id = setTimeout(fire, delaySeconds * 1000);
    this.testTimers.push(id);
  }

  stopRinging() {
    if (this.audio) {
      this.audio.pause();
      this.audio.currentTime = 0;
    }
    const state = this.getState();
    if (state && this.ringingKeys.length > 0) {
      const receipts = { ...(state.receipts || {}) };
      for (const k of this.ringingKeys) {
        if (receipts[k]) receipts[k] = { ...receipts[k], state: 'DISMISSED' };
      }
      this.onReceiptsChanged(receipts);
    }
    this.ringingKeys = [];
    this.onUiUpdate();
  }

  isRinging() {
    return this.ringingKeys.length > 0;
  }

  #startRinging(key, title) {
    if (!this.ringingKeys.includes(key)) {
      this.ringingKeys.push(key);
    }
    this.activeTitle = title;
    try {
      if (!this.audio) {
        this.audio = new Audio('/assets/reminder_chime.wav');
        this.audio.loop = true;
      }
      this.audio.currentTime = 0;
      this.audio.play().catch(() => {});
    } catch {
      // ignore autoplay block
    }
    this.onUiUpdate();
  }

  #notify(title, body, silent) {
    if ('Notification' in globalThis && Notification.permission === 'granted') {
      try {
        new Notification(title, { body, icon: '/assets/icon.svg', silent });
      } catch {
        // some mobile browsers require SW notification
      }
    }
  }
}
