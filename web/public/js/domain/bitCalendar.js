const SHANGHAI_OFFSET_MS = 8 * 60 * 60 * 1000;
const DAY_MS = 24 * 60 * 60 * 1000;

export const WEEKDAYS_SHORT = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];
export const WEEKDAYS_FULL = ['星期一', '星期二', '星期三', '星期四', '星期五', '星期六', '星期日'];

export function pad2(n) {
  return String(n).padStart(2, '0');
}

export function parseDateParts(dateStr) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(dateStr || '').trim());
  if (!match) return null;
  const year = Number(match[1]);
  const month = Number(match[2]);
  const day = Number(match[3]);
  const utc = Date.UTC(year, month - 1, day);
  const check = new Date(utc);
  if (
    check.getUTCFullYear() !== year ||
    check.getUTCMonth() !== month - 1 ||
    check.getUTCDate() !== day
  ) {
    return null;
  }
  return { year, month, day, utc };
}

export function isValidDateStr(dateStr) {
  return parseDateParts(dateStr) !== null;
}

export function parseTimeParts(timeStr) {
  const match = /^(\d{2}):(\d{2})$/.exec(String(timeStr || '').trim());
  if (!match) return null;
  const hour = Number(match[1]);
  const minute = Number(match[2]);
  if (hour < 0 || hour > 23 || minute < 0 || minute > 59) return null;
  return { hour, minute, minuteOfDay: hour * 60 + minute };
}

export function parseDateTimeParts(dtStr) {
  const match = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})$/.exec(String(dtStr || '').trim());
  if (!match) return null;
  const d = parseDateParts(match[1]);
  const t = parseTimeParts(match[2]);
  if (!d || !t) return null;
  return { ...d, ...t, date: match[1], time: match[2], epochMs: d.utc + t.minuteOfDay * 60_000 - SHANGHAI_OFFSET_MS };
}

export function formatUtcDate(utcMs) {
  const d = new Date(utcMs);
  return `${String(d.getUTCFullYear()).padStart(4, '0')}-${pad2(d.getUTCMonth() + 1)}-${pad2(d.getUTCDate())}`;
}

export function addDays(dateStr, deltaDays) {
  const p = parseDateParts(dateStr);
  if (!p) throw new Error(`Invalid date: ${dateStr}`);
  return formatUtcDate(p.utc + deltaDays * DAY_MS);
}

export function addMonthsClamped(dateStr, deltaMonths) {
  const p = parseDateParts(dateStr);
  if (!p) throw new Error(`Invalid date: ${dateStr}`);
  const totalMonths = p.year * 12 + (p.month - 1) + deltaMonths;
  const targetYear = Math.floor(totalMonths / 12);
  const targetMonth = (totalMonths % 12) + 1;
  const lastDay = new Date(Date.UTC(targetYear, targetMonth, 0)).getUTCDate();
  const targetDay = Math.min(p.day, lastDay);
  return `${String(targetYear).padStart(4, '0')}-${pad2(targetMonth)}-${pad2(targetDay)}`;
}

export function addMinutes(dtStr, deltaMinutes) {
  const p = parseDateTimeParts(dtStr);
  if (!p) throw new Error(`Invalid datetime: ${dtStr}`);
  const shanghaiMs = p.utc + p.minuteOfDay * 60_000 + deltaMinutes * 60_000;
  const d = new Date(shanghaiMs);
  const date = formatUtcDate(Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()));
  const time = `${pad2(d.getUTCHours())}:${pad2(d.getUTCMinutes())}`;
  return `${date}T${time}`;
}

export function toShanghaiEpochMs(dtStr) {
  const p = parseDateTimeParts(dtStr);
  if (!p) throw new Error(`Invalid datetime: ${dtStr}`);
  return p.epochMs;
}

export function dayOfWeekIso(dateStr) {
  const p = parseDateParts(dateStr);
  if (!p) throw new Error(`Invalid date: ${dateStr}`);
  const day = new Date(p.utc).getUTCDay();
  return day === 0 ? 7 : day;
}

export function previousOrSameMonday(dateStr) {
  const dow = dayOfWeekIso(dateStr);
  return addDays(dateStr, -(dow - 1));
}

export function daysBetween(startDateStr, endDateStr) {
  const a = parseDateParts(startDateStr);
  const b = parseDateParts(endDateStr);
  if (!a || !b) throw new Error('Invalid date range');
  return Math.round((b.utc - a.utc) / DAY_MS);
}

export function nowShanghai(nowMs = Date.now()) {
  const d = new Date(nowMs + SHANGHAI_OFFSET_MS);
  const year = d.getUTCFullYear();
  const month = d.getUTCMonth() + 1;
  const day = d.getUTCDate();
  const hour = d.getUTCHours();
  const minute = d.getUTCMinutes();
  const date = `${String(year).padStart(4, '0')}-${pad2(month)}-${pad2(day)}`;
  const time = `${pad2(hour)}:${pad2(minute)}`;
  return {
    year,
    month,
    day,
    hour,
    minute,
    minuteOfDay: hour * 60 + minute,
    date,
    time,
    dateTime: `${date}T${time}`,
    epochMs: nowMs,
  };
}

export function toMinuteOfDay(timeStr) {
  const p = parseTimeParts(timeStr);
  return p ? p.minuteOfDay : 0;
}

export const DisplayTime = {
  shortDate(dateStr) {
    const p = parseDateParts(dateStr);
    return p ? `${p.month}月${p.day}日` : dateStr;
  },
  date(dateStr, includeYear = false) {
    const p = parseDateParts(dateStr);
    if (!p) return dateStr;
    return includeYear ? `${p.year}年${p.month}月${p.day}日` : `${p.month}月${p.day}日`;
  },
  dotDate(dateStr) {
    const p = parseDateParts(dateStr);
    return p ? `${pad2(p.month)}.${pad2(p.day)}` : dateStr;
  },
  slashDate(dateStr) {
    const p = parseDateParts(dateStr);
    return p ? `${p.month}/${p.day}` : dateStr;
  },
  dateTime(dtStr, includeYear = false) {
    const p = parseDateTimeParts(dtStr);
    if (!p) return dtStr;
    return `${this.date(p.date, includeYear)} ${p.time}`;
  },
  start(startDt, endDt) {
    const s = parseDateTimeParts(startDt);
    const e = parseDateTimeParts(endDt);
    if (!s || !e) return startDt;
    return this.dateTime(startDt, s.year !== e.year);
  },
  end(startDt, endDt) {
    const s = parseDateTimeParts(startDt);
    const e = parseDateTimeParts(endDt);
    if (!s || !e) return endDt;
    const nextDay = addDays(s.date, 1) === e.date;
    return (nextDay ? '次日 ' : '') + this.dateTime(endDt, s.year !== e.year);
  },
  range(startDt, endDt) {
    const s = parseDateTimeParts(startDt);
    const e = parseDateTimeParts(endDt);
    if (!s || !e) return `${startDt}—${endDt}`;
    return `${this.start(startDt, endDt)}—${s.date === e.date ? e.time : this.end(startDt, endDt)}`;
  },
};

const PERIOD_TIMES = [
  ['08:00', '08:45'],
  ['08:50', '09:35'],
  ['09:55', '10:40'],
  ['10:45', '11:30'],
  ['11:35', '12:20'],
  ['13:20', '14:05'],
  ['14:10', '14:55'],
  ['15:15', '16:00'],
  ['16:05', '16:50'],
  ['16:55', '17:40'],
  ['18:30', '19:15'],
  ['19:20', '20:05'],
  ['20:10', '20:55'],
];

const MORNING_TIMES = [
  ['07:00', '07:30'],
  ['07:30', '08:00'],
];

const EVENING_TIMES = [
  ['21:15', '22:00'],
  ['22:15', '23:00'],
];

export const BitAcademicCalendar = {
  schoolId: 'bit',
  SOURCE_ID: 'bit-undergraduate',
  zone: 'Asia/Shanghai',
  defaultWeekOneMonday: '2026-09-21',
  MAX_SUPPORTED_WEEK: 60,
  campusLocationPrefix: '良乡校区',

  periods: PERIOD_TIMES.map(([start, end], idx) => ({
    label: String(idx + 1),
    start,
    end,
    startMin: toMinuteOfDay(start),
    endMin: toMinuteOfDay(end),
    period: idx + 1,
  })),

  slots: [
    ...MORNING_TIMES.map(([start, end]) => ({
      label: '早间',
      start,
      end,
      startMin: toMinuteOfDay(start),
      endMin: toMinuteOfDay(end),
      period: null,
    })),
    ...PERIOD_TIMES.map(([start, end], idx) => ({
      label: String(idx + 1),
      start,
      end,
      startMin: toMinuteOfDay(start),
      endMin: toMinuteOfDay(end),
      period: idx + 1,
    })),
    ...EVENING_TIMES.map(([start, end]) => ({
      label: '晚间',
      start,
      end,
      startMin: toMinuteOfDay(start),
      endMin: toMinuteOfDay(end),
      period: null,
    })),
  ],

  defaultSemester() {
    return this.buildSemester(2026, 1, this.defaultWeekOneMonday);
  },

  buildSemester(academicYear = 2026, term = 1, weekOneMonday = this.defaultWeekOneMonday) {
    return {
      id: `${this.schoolId}-${academicYear}-${term === 1 ? 'fall' : 'spring'}`,
      name: `${academicYear}—${academicYear + 1} 学年${term === 1 ? '第一' : '第二'}学期`,
      academicYear,
      term,
      weekOneMonday,
    };
  },

  weekOf(dateStr, semester = this.defaultSemester()) {
    const monday = previousOrSameMonday(dateStr);
    return Math.floor(daysBetween(semester.weekOneMonday, monday) / 7) + 1;
  },

  monday(week, semester = this.defaultSemester()) {
    return addDays(semester.weekOneMonday, (week - 1) * 7);
  },

  occurrences(timetable, week) {
    if (!timetable || !Array.isArray(timetable.courses) || !Array.isArray(timetable.meetings)) return [];
    const courseMap = new Map(timetable.courses.map((c) => [c.id, c]));
    const weekMonday = this.monday(week, timetable.semester);
    const items = [];
    for (const rule of timetable.meetings) {
      if (!rule.weeks || !rule.weeks.includes(week)) continue;
      const course = courseMap.get(rule.courseId);
      const first = this.periods[rule.firstPeriod - 1];
      const last = this.periods[rule.lastPeriod - 1];
      if (!course || !first || !last) continue;
      const date = addDays(weekMonday, rule.weekday - 1);
      items.push({
        course,
        rule,
        start: `${date}T${first.start}`,
        end: `${date}T${last.end}`,
      });
    }
    return items.sort((a, b) => {
      if (a.start !== b.start) return a.start < b.start ? -1 : 1;
      if (a.course.name !== b.course.name) return a.course.name.localeCompare(b.course.name, 'zh-CN');
      return a.rule.id < b.rule.id ? -1 : a.rule.id > b.rule.id ? 1 : 0;
    });
  },

  compactLocation(location) {
    const original = String(location || '').trim();
    const prefix = this.campusLocationPrefix;
    if (!prefix || !original.startsWith(prefix)) return original;
    const trimmed = original.slice(prefix.length).replace(/^[\s，,：:\-—]+/, '');
    return trimmed || original;
  },

  courseTimeRange(rule) {
    const first = this.periods[rule.firstPeriod - 1];
    const last = this.periods[rule.lastPeriod - 1];
    if (!first || !last) return '';
    return `${first.start}—${last.end}`;
  },
};
