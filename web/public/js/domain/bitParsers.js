import { BitAcademicCalendar } from './bitCalendar.js';
import { importId } from './cryptoHash.js';

export const WeekPatternParser = {
  tokenRe: /^(\d+)(?:-(\d+))?周?(?:\(([单双])周?\))?$/,

  parse(raw) {
    const text = String(raw || '')
      .replaceAll('，', ',')
      .replaceAll('、', ',')
      .replaceAll('（', '(')
      .replaceAll('）', ')')
      .replace(/[—–－~～至]/g, '-')
      .replace(/[\s\u00a0]+/g, '');
    if (!text || text.length > 512) return { ok: false };
    const weeks = new Set();
    for (const part of text.split(',')) {
      const m = this.tokenRe.exec(part);
      if (!m) return { ok: false };
      const first = Number(m[1]);
      const last = m[2] ? Number(m[2]) : first;
      if (
        !Number.isInteger(first) ||
        !Number.isInteger(last) ||
        first < 1 ||
        first > BitAcademicCalendar.MAX_SUPPORTED_WEEK ||
        last < first ||
        last > BitAcademicCalendar.MAX_SUPPORTED_WEEK
      ) {
        return { ok: false };
      }
      const parity = m[3] || '';
      for (let w = first; w <= last; w++) {
        if (!parity || (parity === '单' ? w % 2 === 1 : w % 2 === 0)) {
          weeks.add(w);
        }
      }
    }
    if (weeks.size === 0) return { ok: false };
    return { ok: true, weeks: Array.from(weeks).sort((a, b) => a - b) };
  },

  format(weeks) {
    const sorted = Array.from(new Set(weeks)).sort((a, b) => a - b);
    const groups = [];
    let i = 0;
    while (i < sorted.length) {
      const first = sorted[i];
      let last = first;
      while (i + 1 < sorted.length && sorted[i + 1] === last + 1) {
        last = sorted[++i];
      }
      groups.push(first === last ? `${first}` : `${first}-${last}`);
      i++;
    }
    return `${groups.join(',')}周`;
  },
};

export const SnapshotValidator = {
  MAX_ROWS: 120,
  MAX_COLUMNS: 32,
  MAX_CELL_CHARS: 2_000,
  MAX_TEXT_CHARS: 48_000,
  weekdayLabels: {
    星期一: 1, 周一: 1,
    星期二: 2, 周二: 2,
    星期三: 3, 周三: 3,
    星期四: 4, 周四: 4,
    星期五: 5, 周五: 5,
  },

  validate(rows) {
    if (!Array.isArray(rows) || rows.length > this.MAX_ROWS) return { ok: false, issue: 'TOO_LARGE' };
    let textChars = 0;
    const normalized = [];
    for (const row of rows) {
      if (!Array.isArray(row) || row.length > this.MAX_COLUMNS) return { ok: false, issue: 'TOO_LARGE' };
      const normalizedRow = [];
      for (const cell of row) {
        const raw = String(cell ?? '');
        if (raw.length > this.MAX_CELL_CHARS) return { ok: false, issue: 'TOO_LARGE' };
        const text = raw.trim();
        textChars += text.length;
        if (textChars > this.MAX_TEXT_CHARS) return { ok: false, issue: 'TOO_LARGE' };
        normalizedRow.push(text);
      }
      if (normalizedRow.some((c) => c.length > 0)) normalized.push(normalizedRow);
    }
    if (normalized.length === 0) return { ok: false, issue: 'EMPTY' };
    const hasHeader = normalized.some((row) => {
      const days = new Set();
      for (const cell of row) {
        for (const line of cell.split(/\r?\n/)) {
          const val = this.weekdayLabels[line.trim()];
          if (val) {
            days.add(val);
            break;
          }
        }
      }
      return [1, 2, 3, 4, 5].every((d) => days.has(d));
    });
    if (!hasHeader) return { ok: false, issue: 'NOT_TIMETABLE' };
    return { ok: true, snapshot: { rows: normalized } };
  },
};

export function computePlanConflicts(meetings) {
  const conflicts = [];
  for (let i = 0; i < meetings.length; i++) {
    const first = meetings[i];
    const firstWeeks = new Set(first.weeks);
    for (let j = i + 1; j < meetings.length; j++) {
      const second = meetings[j];
      if (
        first.weekday === second.weekday &&
        first.firstPeriod <= second.lastPeriod &&
        second.firstPeriod <= first.lastPeriod &&
        second.weeks.some((w) => firstWeeks.has(w))
      ) {
        conflicts.push([first, second]);
      }
    }
  }
  return conflicts;
}

export function isPlanValidForSave(plan) {
  if (!plan || !Array.isArray(plan.courses) || !Array.isArray(plan.meetings)) return false;
  if (plan.courses.length === 0 || plan.meetings.length === 0) return false;
  if (plan.courses.length > 300 || plan.meetings.length > 1_000) return false;
  const courseIds = new Set(plan.courses.map((c) => c.id));
  if (courseIds.size !== plan.courses.length) return false;
  if (new Set(plan.meetings.map((m) => m.id)).size !== plan.meetings.length) return false;
  if (plan.courses.some((c) => !c.id?.trim() || !c.code?.trim() || !c.name?.trim())) return false;
  const maxPeriod = BitAcademicCalendar.periods.length;
  const maxWeek = BitAcademicCalendar.MAX_SUPPORTED_WEEK;
  return plan.meetings.every(
    (m) =>
      courseIds.has(m.courseId) &&
      m.weekday >= 1 &&
      m.weekday <= 7 &&
      m.firstPeriod >= 1 &&
      m.firstPeriod <= maxPeriod &&
      m.lastPeriod >= m.firstPeriod &&
      m.lastPeriod <= maxPeriod &&
      Array.isArray(m.weeks) &&
      m.weeks.length > 0 &&
      m.weeks.every((w) => w >= 1 && w <= maxWeek) &&
      typeof m.location === 'string' &&
      m.location.trim().length > 0
  );
}

const WEEKDAY_HEADERS = ['周一', '周二', '周三', '周四', '周五', '周六', '周日'];

export function buildSnapshotFromMeetings(courses, meetings) {
  const courseMap = new Map(courses.map((c) => [c.id, c]));
  const byDay = Array.from({ length: 7 }, (_, i) => {
    const day = i + 1;
    return meetings
      .filter((m) => m.weekday === day)
      .map((rule) => {
        const course = courseMap.get(rule.courseId);
        const periods =
          rule.firstPeriod === rule.lastPeriod
            ? `第${rule.firstPeriod}节`
            : `第${rule.firstPeriod}-${rule.lastPeriod}节`;
        return [course?.name || '', rule.teacher, WeekPatternParser.format(rule.weeks), periods, rule.location]
          .filter((x) => x && x.trim().length > 0)
          .join('\n');
      });
  });
  const rowCount = Math.max(1, ...byDay.map((col) => col.length));
  const rows = [WEEKDAY_HEADERS];
  for (let r = 0; r < rowCount; r++) {
    rows.push(byDay.map((col) => col[r] || ''));
  }
  return SnapshotValidator.validate(rows);
}

function cleanString(obj, key) {
  const val = obj?.[key];
  if (val === null || val === undefined) return '';
  return String(val).trim();
}

function optIntFlexible(obj, key) {
  const val = obj?.[key];
  if (val === null || val === undefined) return 0;
  if (typeof val === 'number') return Math.trunc(val);
  if (typeof val === 'string') {
    const n = Number.parseInt(val.trim(), 10);
    return Number.isNaN(n) ? 0 : n;
  }
  return 0;
}

export const BitJsonCourseParser = {
  parse(body, semester, requestedTerm) {
    let root;
    try {
      root = typeof body === 'string' ? JSON.parse(body) : body;
    } catch {
      throw new Error('教学中心返回了非 JSON 课表响应');
    }
    const rows = root?.datas?.cxxszhxqkb?.rows;
    if (!Array.isArray(rows)) {
      throw new Error('教学中心未返回预期的课表数据（cxxszhxqkb）');
    }

    const courses = new Map();
    const meetings = new Map();
    const labels = new Set();
    const maxPeriod = BitAcademicCalendar.periods.length;
    const maxWeek = BitAcademicCalendar.MAX_SUPPORTED_WEEK;

    for (const row of rows) {
      if (!row || typeof row !== 'object') {
        throw new Error('教学中心课表条目格式异常');
      }
      const rowTerm = cleanString(row, 'XNXQDM');
      if (rowTerm) labels.add(rowTerm);

      const code = cleanString(row, 'KCH');
      const name = cleanString(row, 'KCM') || code;
      if (!name) throw new Error('教学中心课程缺少名称与编号');
      const effectiveCode = code || name;
      const classNumber = (cleanString(row, 'KXH') || cleanString(row, 'JXBMC') || cleanString(row, 'JXBID')).slice(0, 32);
      const teacher = cleanString(row, 'SKJS');
      const location = cleanString(row, 'JASMC') || '地点待定';
      const weekMask = cleanString(row, 'SKZC');
      const weekday = optIntFlexible(row, 'SKXQ');
      const firstPeriod = optIntFlexible(row, 'KSJC');
      const lastPeriod = optIntFlexible(row, 'JSJC');

      if (/[^01]/.test(weekMask)) {
        throw new Error('教学中心课程周次位图格式无效');
      }

      const courseId = importId(BitAcademicCalendar.SOURCE_ID, semester.id, effectiveCode, classNumber);
      if (!courses.has(courseId)) {
        courses.set(courseId, { id: courseId, code: effectiveCode, name, classNumber });
      }

      const unscheduled = !weekMask.includes('1') && weekday === 0 && firstPeriod === 0 && lastPeriod === 0;
      if (unscheduled) continue;

      const weeks = [];
      for (let pos = 0; pos < weekMask.length; pos++) {
        if (weekMask[pos] === '1') {
          const w = pos + 1;
          if (w > maxWeek) throw new Error('教学中心课程周次超出支持范围');
          weeks.push(w);
        }
      }
      if (weeks.length === 0 || weekday < 1 || weekday > 7 || firstPeriod < 1 || firstPeriod > maxPeriod || lastPeriod < firstPeriod || lastPeriod > maxPeriod) {
        throw new Error('教学中心课程节次或星期数据不完整');
      }

      const meetingId = importId(courseId, teacher, String(weekday), String(firstPeriod), String(lastPeriod), weeks.join(','), location);
      meetings.set(meetingId, {
        id: meetingId,
        courseId,
        teacher,
        weekday,
        firstPeriod,
        lastPeriod,
        weeks,
        location,
      });
    }

    const courseList = Array.from(courses.values());
    const meetingList = Array.from(meetings.values());
    const snap = buildSnapshotFromMeetings(courseList, meetingList);
    if (!snap.ok) {
      throw new Error('教学中心课表规模超出本地限制');
    }

    const conflicts = computePlanConflicts(meetingList);
    return {
      plan: {
        courses: courseList,
        meetings: meetingList,
        unresolved: [],
        conflicts,
        snapshot: snap.snapshot,
        semester,
      },
      semesterLabels: labels.size > 0 ? Array.from(labels) : [requestedTerm],
    };
  },
};

export const BitCourseParser = {
  titleRe: /^(本?[A-Za-z][A-Za-z0-9_-]*[0-9][A-Za-z0-9_-]*)\s+(.+?)(?:\[([^\]\n]+)\])?$/,
  scheduleRe: /^(.+?)[,，]\s*(?:星期|周)([一二三四五六日天])\s*[,，]\s*第?(\d+)节(?:\s*[-—–至]\s*第?(\d+)节)?(?:\s*[,，]\s*(.*))?$/,
  weekdays: { 一: 1, 二: 2, 三: 3, 四: 4, 五: 5, 六: 6, 日: 7, 天: 7 },
  axisRe: /^[\d\s:：/\-—–年月日节第上下午夜间早晚时分课次（）()]+$/,

  isAxis(text) {
    if (['节次', '时间', '上课时间', '课程表'].includes(text)) return true;
    return text.split(/\r?\n/).every((line) => {
      const t = line.trim();
      return Boolean(SnapshotValidator.weekdayLabels[t]) || this.axisRe.test(t);
    });
  },

  parse(snapshot, semester = BitAcademicCalendar.defaultSemester()) {
    const courses = new Map();
    const meetings = new Map();
    const unresolved = [];
    const seenUnresolved = new Set();
    const pushUnresolved = (item) => {
      const key = `${item.row}:${item.column}:${item.issue}:${item.text}`;
      if (!seenUnresolved.has(key)) {
        seenUnresolved.add(key);
        unresolved.push(item);
      }
    };

    snapshot.rows.forEach((cells, row) => {
      const headerCount = cells.filter((c) => c.split(/\r?\n/).some((l) => Boolean(SnapshotValidator.weekdayLabels[l.trim()]))).length;
      if (headerCount >= 5) return;

      cells.forEach((raw, column) => {
        const text = raw.replace(/\u00a0|\u3000/g, ' ').trim();
        if (!text || this.isAxis(text)) return;
        const lines = text.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
        let index = 0;
        while (index < lines.length) {
          const heading = this.titleRe.exec(lines[index]);
          if (!heading) {
            let end = index + 1;
            while (end < lines.length && !this.titleRe.test(lines[end])) end++;
            pushUnresolved({
              text: lines.slice(index, end).join('\n'),
              issue: 'UNKNOWN_FORMAT',
              row,
              column,
            });
            index = end;
            continue;
          }
          const code = heading[1].replace(/^本/, '');
          const name = heading[2].trim();
          const classNumber = (heading[3] || '').trim();
          const courseId = importId(BitAcademicCalendar.SOURCE_ID, semester.id, code, classNumber);
          courses.set(courseId, { id: courseId, code, name, classNumber });
          const begin = index++;
          let teacher = '';
          if (index < lines.length && !this.titleRe.test(lines[index]) && !this.scheduleRe.test(lines[index])) {
            teacher = lines[index++].replace(/^教师[：:]/, '').trim();
          }
          let foundSchedule = false;
          while (index < lines.length && !this.titleRe.test(lines[index])) {
            const line = lines[index++];
            const match = this.scheduleRe.exec(line);
            if (!match) {
              pushUnresolved({
                text: lines.slice(begin, index).join('\n'),
                issue: 'UNKNOWN_FORMAT',
                row,
                column,
              });
              continue;
            }
            foundSchedule = true;
            const weeksRes = WeekPatternParser.parse(match[1]);
            const first = Number.parseInt(match[3], 10) || 0;
            const last = match[4] ? Number.parseInt(match[4], 10) || 0 : first;
            const location = (match[5] || '').trim();
            let issue = null;
            if (!weeksRes.ok) issue = 'INVALID_WEEKS';
            else if (first < 1 || first > BitAcademicCalendar.periods.length || last < first || last > BitAcademicCalendar.periods.length) {
              issue = 'INVALID_PERIODS';
            } else if (!location) issue = 'MISSING_LOCATION';

            if (issue) {
              pushUnresolved({
                text: lines.slice(begin, index).join('\n'),
                issue,
                row,
                column,
              });
              continue;
            }

            const weekday = this.weekdays[match[2]];
            const weeks = weeksRes.weeks;
            const id = importId(courseId, teacher, String(weekday), String(first), String(last), weeks.join(','), location);
            meetings.set(id, { id, courseId, teacher, weekday, firstPeriod: first, lastPeriod: last, weeks, location });
          }
          if (!foundSchedule) {
            pushUnresolved({
              text: lines.slice(begin, index).join('\n'),
              issue: 'UNKNOWN_FORMAT',
              row,
              column,
            });
          }
        }
      });
    });

    const courseList = Array.from(courses.values());
    const meetingList = Array.from(meetings.values());
    return {
      courses: courseList,
      meetings: meetingList,
      unresolved,
      conflicts: computePlanConflicts(meetingList),
      snapshot,
      semester,
    };
  },

  parsePastedTableText(rawText, semester = BitAcademicCalendar.defaultSemester()) {
    const trimmed = String(rawText || '').trim();
    if (!trimmed) throw new Error('请输入课表文本或 JSON');
    const lines = trimmed.split(/\r?\n/).filter((l) => l.trim().length > 0);
    // Support TSV/tab-separated table pasted from jxzx webpage or cell blocks separated by blank lines
    const tabRows = lines.map((line) => line.split('\t').map((c) => c.trim()));
    if (tabRows.some((r) => r.length >= 5)) {
      const valid = SnapshotValidator.validate(tabRows);
      if (valid.ok) {
        return this.parse(valid.snapshot, semester);
      }
    }
    // Fallback: treat blank-line blocks as cells under synthetic Mon-Fri header so BitCourseParser handles free pasted blocks
    const blocks = trimmed.split(/\r?\n\s*\r?\n/).map((b) => b.trim()).filter(Boolean);
    const header = ['周一', '周二', '周三', '周四', '周五'];
    const rows = [header];
    for (let i = 0; i < blocks.length; i += 5) {
      const slice = blocks.slice(i, i + 5);
      while (slice.length < 5) slice.push('');
      rows.push(slice);
    }
    const valid = SnapshotValidator.validate(rows);
    if (!valid.ok) throw new Error('未识别到有效的课表格式');
    return this.parse(valid.snapshot, semester);
  },
};

export const SemesterLabels = {
  labelRe: /(20\d{2})\s*[-—－–]\s*(20\d{2})\s*(?:学年)?\s*(?:第?\s*([一二12])\s*学期|[-—－]\s*([12]))/g,

  extract(labels) {
    if (!Array.isArray(labels) || labels.length > 40 || labels.some((l) => String(l).length > 160)) return null;
    const found = new Set();
    for (const text of labels) {
      this.labelRe.lastIndex = 0;
      let m;
      while ((m = this.labelRe.exec(String(text))) !== null) {
        const year = Number(m[1]);
        if (Number(m[2]) !== year + 1) continue;
        const tRaw = m[3] || m[4];
        const term = tRaw === '1' || tRaw === '一' ? 1 : 2;
        found.add(`${year}-${term}`);
      }
    }
    return found;
  },

  matches(labels, settings) {
    const extracted = this.extract(labels);
    if (!extracted || extracted.size !== 1) return false;
    return extracted.has(`${settings.academicYear}-${settings.term}`);
  },
};

export const RefreshPolicy = {
  decide(previous, plan) {
    const expected = plan.calendarBeforeSync || plan.semester;
    if (
      (previous && previous.semester?.id !== expected.id) ||
      !isPlanValidForSave(plan) ||
      (plan.unresolved?.length || 0) > 0 ||
      (plan.conflicts?.length || 0) > 0
    ) {
      return 'REVIEW';
    }
    if (previous) {
      const nextCourseIds = new Set(plan.courses.map((c) => c.id));
      if (previous.courses.some((old) => !nextCourseIds.has(old.id)) || plan.meetings.length < previous.meetings.length) {
        return 'REVIEW';
      }
      const sameSem = previous.semester?.id === plan.semester.id && previous.semester?.weekOneMonday === plan.semester.weekOneMonday;
      const prevCourses = new Set(previous.courses.map((c) => JSON.stringify([c.id, c.code, c.name, c.classNumber])));
      const nextCourses = new Set(plan.courses.map((c) => JSON.stringify([c.id, c.code, c.name, c.classNumber])));
      const prevMeetings = new Set(previous.meetings.map((m) => JSON.stringify([m.id, m.courseId, m.teacher, m.weekday, m.firstPeriod, m.lastPeriod, m.weeks, m.location])));
      const nextMeetings = new Set(plan.meetings.map((m) => JSON.stringify([m.id, m.courseId, m.teacher, m.weekday, m.firstPeriod, m.lastPeriod, m.weeks, m.location])));
      const sameCourses = prevCourses.size === nextCourses.size && [...prevCourses].every((x) => nextCourses.has(x));
      const sameMeetings = prevMeetings.size === nextMeetings.size && [...prevMeetings].every((x) => nextMeetings.has(x));
      if (sameSem && sameCourses && sameMeetings && (!previous.reviewNotes || previous.reviewNotes.length === 0)) {
        return 'UNCHANGED';
      }
    }
    return 'APPLY';
  },
};
