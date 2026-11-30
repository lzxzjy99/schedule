import {
  BitAcademicCalendar,
  addDays,
  addMinutes,
  addMonthsClamped,
  dayOfWeekIso,
  parseDateParts,
  parseDateTimeParts,
  parseTimeParts,
} from './bitCalendar.js';

export const RepeatFrequencies = [
  { id: 'NONE', label: '不重复' },
  { id: 'DAILY', label: '每天' },
  { id: 'WEEKDAYS', label: '每个工作日' },
  { id: 'WEEKLY', label: '每周' },
  { id: 'MONTHLY', label: '每月' },
];

export const MAX_REPEAT_COUNT = 365;
export const MAX_TITLE = 80;
export const MAX_LOCATION = 120;
export const MAX_DURATION = 23 * 60 + 59;
export const MIN_YEAR = 1970;
export const MAX_YEAR = 9998;

export function repeatLabel(freqId) {
  return RepeatFrequencies.find((f) => f.id === freqId)?.label || '不重复';
}

export function withEnd(event) {
  return {
    ...event,
    end: addMinutes(event.start, event.durationMinutes),
    occurrenceId: event.seriesStart ? `${event.id}@${event.start}` : event.id,
  };
}

export function eventSeriesBase(event) {
  if (!event.seriesStart) return withEnd(event);
  return withEnd({ ...event, start: event.seriesStart, seriesStart: null });
}

export function isValidRepeat(repeat) {
  if (!repeat) return true;
  const freq = repeat.frequency || 'NONE';
  const count = Number(repeat.count ?? 1);
  if (!Number.isInteger(count)) return false;
  if (freq === 'NONE') return count === 1;
  return ['DAILY', 'WEEKDAYS', 'WEEKLY', 'MONTHLY'].includes(freq) && count >= 2 && count <= MAX_REPEAT_COUNT;
}

export function expandEventOccurrences(event) {
  const base = eventSeriesBase(event);
  const repeat = base.repeat || { frequency: 'NONE', count: 1 };
  if (repeat.frequency === 'NONE') return [base];
  const [startDate, startTime] = base.start.split('T');
  const results = [];
  let currentWeekdayDate = startDate;
  for (let i = 0; i < repeat.count; i++) {
    let occDate = startDate;
    if (repeat.frequency === 'DAILY') {
      occDate = addDays(startDate, i);
    } else if (repeat.frequency === 'WEEKLY') {
      occDate = addDays(startDate, i * 7);
    } else if (repeat.frequency === 'MONTHLY') {
      occDate = addMonthsClamped(startDate, i);
    } else if (repeat.frequency === 'WEEKDAYS') {
      if (i > 0) {
        do {
          currentWeekdayDate = addDays(currentWeekdayDate, 1);
        } while (dayOfWeekIso(currentWeekdayDate) >= 6);
      }
      occDate = currentWeekdayDate;
    }
    results.push(withEnd({ ...base, start: `${occDate}T${startTime}`, seriesStart: base.start }));
  }
  return results;
}

export function eventsInRange(events, fromDt, untilDt) {
  const out = [];
  for (const event of events) {
    for (const occ of expandEventOccurrences(event)) {
      if (occ.start < untilDt && occ.end > fromDt) {
        out.push(occ);
      }
    }
  }
  return out.sort((a, b) => (a.start < b.start ? -1 : a.start > b.start ? 1 : a.id.localeCompare(b.id)));
}

export function isValidStart(dtStr) {
  const p = parseDateTimeParts(dtStr);
  return p !== null && p.year >= MIN_YEAR && p.year <= MAX_YEAR;
}

export const EventRules = {
  MAX_TITLE,
  MAX_LOCATION,
  MAX_DURATION,
  MIN_YEAR,
  MAX_YEAR,

  isValidStart,

  validationIssue(event) {
    if (!event || !event.id || !event.id.trim() || event.id.length > 100) return 'IDENTITY';
    if (typeof event.title !== 'string' || !event.title.trim() || event.title !== event.title.trim() || event.title.length > MAX_TITLE) {
      return 'TITLE';
    }
    const loc = event.location ?? '';
    if (typeof loc !== 'string' || loc !== loc.trim() || loc.length > MAX_LOCATION) return 'LOCATION';
    if (!Number.isInteger(event.durationMinutes) || event.durationMinutes < 1 || event.durationMinutes > MAX_DURATION) {
      return 'DURATION';
    }
    if (!Number.isInteger(event.revision ?? 0) || (event.revision ?? 0) < 0) return 'REVISION';
    if (!isValidStart(event.start)) return 'START';
    const repeat = event.repeat || { frequency: 'NONE', count: 1 };
    if (!isValidRepeat(repeat)) return 'REPEAT';
    if (repeat.frequency === 'WEEKDAYS' && dayOfWeekIso(event.start.slice(0, 10)) >= 6) return 'REPEAT';
    return null;
  },

  isValid(event) {
    return this.validationIssue(event) === null;
  },

  overlaps(aStart, aEnd, bStart, bEnd) {
    return aStart < bEnd && bStart < aEnd;
  },

  conflicts(candidateEvent, existingEvents, timetable) {
    const issue = this.validationIssue(candidateEvent);
    if (issue) throw new Error(`Invalid event: ${issue}`);

    const candidateOccurrences = expandEventOccurrences(candidateEvent);
    const otherOccurrences = existingEvents
      .filter((e) => e.id !== candidateEvent.id)
      .flatMap(expandEventOccurrences);

    const conflicts = new Map();
    for (const cand of candidateOccurrences) {
      for (const other of otherOccurrences) {
        if (this.overlaps(cand.start, cand.end, other.start, other.end)) {
          const key = `event:${other.occurrenceId}:${other.revision || 0}`;
          conflicts.set(key, { key, title: other.title, start: other.start, end: other.end });
        }
      }

      if (timetable) {
        const startDate = cand.start.slice(0, 10);
        const endMinusOneDate = addMinutes(cand.end, -1).slice(0, 10);
        const firstWeek = Math.max(1, BitAcademicCalendar.weekOf(startDate, timetable.semester));
        const lastWeek = Math.min(BitAcademicCalendar.MAX_SUPPORTED_WEEK, BitAcademicCalendar.weekOf(endMinusOneDate, timetable.semester));
        for (let w = firstWeek; w <= lastWeek; w++) {
          for (const occ of BitAcademicCalendar.occurrences(timetable, w)) {
            if (this.overlaps(cand.start, cand.end, occ.start, occ.end)) {
              const key = `course:${occ.rule.id}:${occ.start}`;
              conflicts.set(key, { key, title: occ.course.name, start: occ.start, end: occ.end });
            }
          }
        }
      }
    }

    return Array.from(conflicts.values()).sort((a, b) => (a.start < b.start ? -1 : a.start > b.start ? 1 : a.key.localeCompare(b.key)));
  },
};

export const DeadlineRules = {
  isValidDue(due) {
    if (!due) return false;
    const d = parseDateParts(due.date);
    if (!d || d.year < MIN_YEAR || d.year > MAX_YEAR) return false;
    if (due.time !== null && due.time !== undefined && due.time !== '') {
      return parseTimeParts(due.time) !== null;
    }
    return true;
  },

  isValid(task) {
    return (
      task &&
      typeof task.id === 'string' &&
      task.id.trim().length > 0 &&
      task.id.length <= 100 &&
      typeof task.title === 'string' &&
      task.title.trim().length > 0 &&
      task.title === task.title.trim() &&
      task.title.length <= MAX_TITLE &&
      this.isValidDue(task.due) &&
      Number.isInteger(task.revision ?? 0) &&
      (task.revision ?? 0) >= 0
    );
  },

  hasPassed(due, now) {
    if (!due) return false;
    if (!due.time) return now.date > due.date;
    return now.dateTime >= `${due.date}T${due.time}`;
  },
};

export function defaultSettings() {
  return {
    academicYear: 2026,
    term: 1,
    weekOneMonday: BitAcademicCalendar.defaultWeekOneMonday,
    eventPresets: ['写作业', '开会', '自习', '运动'],
    refreshMinutes: 0,
    revision: 0,
    remindersEnabled: true,
    reminderMinutes: 30,
    eventRemindersEnabled: true,
    eventReminderMinutes: 10,
    theme: 'system', // 'system' | 'light' | 'dark'
  };
}

export function validateSettings(settings) {
  const year = settings.academicYear;
  const term = settings.term;
  const monday = parseDateParts(settings.weekOneMonday);
  if (!Number.isInteger(year) || year < 2000 || year > 2100) return 'YEAR';
  if (term !== 1 && term !== 2) return 'TERM';
  if (!monday || monday.year < year || monday.year > year + 1 || dayOfWeekIso(settings.weekOneMonday) !== 1) return 'START';
  const presets = settings.eventPresets || [];
  if (presets.length > 12) return 'PRESET_COUNT';
  if (presets.some((p) => typeof p !== 'string' || !p.trim() || p !== p.trim() || p.length > 20)) return 'PRESET_LENGTH';
  if (new Set(presets).size !== presets.length) return 'PRESET_DUPLICATE';
  const rm = settings.reminderMinutes;
  const erm = settings.eventReminderMinutes;
  if (!Number.isInteger(rm) || rm < 1 || rm > 1440) return 'REMINDER';
  if (!Number.isInteger(erm) || erm < 0 || erm > 1440) return 'EVENT_REMINDER';
  return null;
}

export const SETTINGS_ISSUE_TEXT = {
  YEAR: '学年起始年份应为 2000—2100。',
  TERM: '请选择第一学期或第二学期。',
  START: '第 1 周起点应为所选学年内的周一。',
  PRESET_COUNT: '常用日程标题最多 12 项。',
  PRESET_LENGTH: '每个日程标题应为 1—20 字。',
  PRESET_DUPLICATE: '常用日程标题不能重复。',
  REMINDER: '课程提前提醒应为 1—1440 分钟。',
  EVENT_REMINDER: '日程提前提醒应为 0—1440 分钟。',
};
