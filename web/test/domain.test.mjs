import test from 'node:test';
import assert from 'node:assert/strict';
import {
  BitAcademicCalendar,
  DisplayTime,
  addMinutes,
  nowShanghai,
} from '../public/js/domain/bitCalendar.js';
import {
  CompactTimetableAxis,
  boardItems,
  hiddenBoardEvents,
  timetableHighlight,
} from '../public/js/domain/timetableLayout.js';
import {
  DeadlineRules,
  EventRules,
  defaultSettings,
  expandEventOccurrences,
  validateSettings,
} from '../public/js/domain/eventRules.js';
import {
  BitCourseParser,
  BitJsonCourseParser,
  RefreshPolicy,
  SemesterLabels,
  SnapshotValidator,
  WeekPatternParser,
} from '../public/js/domain/bitParsers.js';
import { MessageJsonCodec, containsSensitiveSecret } from '../public/js/domain/messageCodec.js';
import { exportCalendarIcs } from '../public/js/domain/icsExport.js';

test('BIT academic calendar matches 13 periods, 17 compact rows, and 2026-09-21 anchor', () => {
  assert.equal(BitAcademicCalendar.SOURCE_ID, 'bit-undergraduate');
  assert.equal(BitAcademicCalendar.periods.length, 13);
  assert.equal(BitAcademicCalendar.slots.length, 17);
  assert.equal(BitAcademicCalendar.periods[0].start, '08:00');
  assert.equal(BitAcademicCalendar.periods[12].end, '20:55');
  assert.equal(BitAcademicCalendar.weekOf('2026-10-19'), 5);
  assert.equal(BitAcademicCalendar.weekOf('2026-10-25'), 5);
  assert.equal(BitAcademicCalendar.weekOf('2026-09-20'), 0);
  assert.equal(BitAcademicCalendar.compactLocation('良乡校区文萃楼F202'), '文萃楼F202');
  assert.equal(BitAcademicCalendar.compactLocation('中关村教学楼101'), '中关村教学楼101');
});

test('compact axis collapses breaks and highlights active class or break boundary', () => {
  const axis = new CompactTimetableAxis();
  assert.equal(axis.rowCount, 17);
  assert.equal(axis.boundaries.length, 18);

  const monday = '2026-10-19';
  const inClass = timetableHighlight(monday, { date: '2026-10-19', minuteOfDay: 8 * 60 + 15 }, axis);
  assert.deepEqual(inClass, { day: 0, activeRow: 2, breakBoundary: null });

  const inLunchBreak = timetableHighlight(monday, { date: '2026-10-19', minuteOfDay: 12 * 60 + 40 }, axis);
  assert.deepEqual(inLunchBreak, { day: 0, activeRow: null, breakBoundary: 7 });

  const otherWeek = timetableHighlight('2026-10-12', { date: '2026-10-19', minuteOfDay: 8 * 60 + 15 }, axis);
  assert.equal(otherWeek, null);
});

test('boardItems splits midnight events and lanes overlapping items without covering', () => {
  const axis = new CompactTimetableAxis();
  const monday = '2026-09-21';
  const occ = {
    course: { id: 'c1', code: 'MTH10013', name: '数学分析I', classNumber: '01' },
    rule: { id: 'r1', courseId: 'c1', teacher: '张老师', weekday: 1, firstPeriod: 3, lastPeriod: 4, weeks: [1], location: '良乡校区文萃楼F202' },
    start: '2026-09-21T09:55',
    end: '2026-09-21T11:30',
  };
  const ev = {
    id: 'e1',
    title: '答疑',
    location: '',
    start: '2026-09-21T10:30',
    end: '2026-09-21T11:30',
    durationMinutes: 60,
  };
  const placed = boardItems(monday, [occ], [ev], axis);
  assert.equal(placed.length, 2);
  assert.equal(placed[0].laneCount, 2);
  assert.equal(placed[1].laneCount, 2);
  assert.notEqual(placed[0].lane, placed[1].lane);

  const hiddenOnly = hiddenBoardEvents(monday, [
    { id: 'night', title: '深夜任务', start: '2026-09-21T23:10', end: '2026-09-21T23:50' },
  ], axis);
  assert.equal(hiddenOnly.length, 1);
});

test('repeat event expansion, monthly clamping, weekdays validation, and conflicts', () => {
  const monthly = {
    id: 'm1',
    title: '月会',
    location: '',
    start: '2026-01-31T14:00',
    durationMinutes: 60,
    revision: 0,
    repeat: { frequency: 'MONTHLY', count: 3 },
  };
  const occs = expandEventOccurrences(monthly);
  assert.deepEqual(
    occs.map((o) => o.start),
    ['2026-01-31T14:00', '2026-02-28T14:00', '2026-03-31T14:00']
  );

  const satWeekdays = {
    id: 'w1',
    title: '工作日',
    location: '',
    start: '2026-09-26T09:00', // Saturday
    durationMinutes: 30,
    revision: 0,
    repeat: { frequency: 'WEEKDAYS', count: 3 },
  };
  assert.equal(EventRules.validationIssue(satWeekdays), 'REPEAT');

  const timetable = {
    semester: BitAcademicCalendar.defaultSemester(),
    courses: [{ id: 'c1', code: 'CS101', name: '程序设计', classNumber: '01' }],
    meetings: [{ id: 'r1', courseId: 'c1', teacher: '王老师', weekday: 1, firstPeriod: 1, lastPeriod: 2, weeks: [1], location: '理学楼B101' }],
  };
  const conflictEv = {
    id: 'e2',
    title: '冲突日程',
    location: '',
    start: '2026-09-21T08:30',
    durationMinutes: 45,
    revision: 0,
    repeat: { frequency: 'NONE', count: 1 },
  };
  const conflicts = EventRules.conflicts(conflictEv, [], timetable);
  assert.equal(conflicts.length, 1);
  assert.equal(conflicts[0].title, '程序设计');

  assert.equal(addMinutes('2026-09-21T21:15', 80), '2026-09-21T22:35');
  assert.equal(DisplayTime.end('2026-09-21T23:30', '2026-09-22T00:15'), '次日 9月22日 00:15');
});

test('BitCourseParser parses BIT three-line timetable cells and flags unknown formats', () => {
  const snap = SnapshotValidator.validate([
    ['节次', '周一', '周二', '周三', '周四', '周五'],
    [
      '1-2',
      '本MTH10013 数学分析I（拔尖班）[01]\n张老师\n1周,3-16周,星期一,第3节-第4节,良乡校区文萃楼F202',
      '',
      '本CS20001 算法[02]\n李老师\n2-16周(双),星期三,第1节-第2节,综合教学楼A201',
      '',
      '无法识别文本',
    ],
  ]);
  assert.equal(snap.ok, true);
  const plan = BitCourseParser.parse(snap.snapshot);
  assert.equal(plan.courses.length, 2);
  assert.equal(plan.meetings.length, 2);
  assert.equal(plan.unresolved.length, 1);
  assert.deepEqual(plan.meetings[0].weeks, [1, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16]);
  assert.deepEqual(plan.meetings[1].weeks, [2, 4, 6, 8, 10, 12, 14, 16]);
  assert.equal(WeekPatternParser.format([1, 2, 3, 5, 6]), '1-3,5-6周');
});

test('SemesterLabels, RefreshPolicy, settings, and deadlines validate strictly', () => {
  const settings = defaultSettings();
  assert.equal(validateSettings(settings), null);
  assert.equal(SemesterLabels.matches(['2026-2027-1'], settings), true);
  assert.equal(SemesterLabels.matches(['2026-2027 学年第一学期'], settings), true);
  assert.equal(SemesterLabels.matches(['2026-2027-2'], settings), false);

  const json = JSON.stringify({
    code: '0',
    datas: {
      cxxszhxqkb: {
        rows: [
          { XNXQDM: '2026-2027-1', KCH: 'CS101', KCM: '程序设计', KXH: '01', SKJS: '王老师', JASMC: '理学楼', SKZC: '11', SKXQ: 1, KSJC: 1, JSJC: 2 },
        ],
      },
    },
  });
  const parsed = BitJsonCourseParser.parse(json, BitAcademicCalendar.defaultSemester(), '2026-2027-1');
  assert.equal(RefreshPolicy.decide(null, parsed.plan), 'APPLY');
  const existing = { semester: parsed.plan.semester, courses: parsed.plan.courses, meetings: parsed.plan.meetings, reviewNotes: [] };
  assert.equal(RefreshPolicy.decide(existing, parsed.plan), 'UNCHANGED');

  assert.equal(DeadlineRules.hasPassed({ date: '2026-11-29', time: null }, { date: '2026-11-30', dateTime: '2026-11-30T10:00' }), true);
  assert.equal(DeadlineRules.hasPassed({ date: '2026-11-30', time: null }, { date: '2026-11-30', dateTime: '2026-11-30T23:59' }), false);
  assert.equal(DeadlineRules.hasPassed({ date: '2026-11-30', time: '09:00' }, { date: '2026-11-30', dateTime: '2026-11-30T09:00' }), true);
});

test('MessageJsonCodec verifies verbatim evidence, deadlines, and secret screening', () => {
  const input = { text: '明晚19:00在文萃楼A101开班会，时长60分钟。本周五前提交实验报告。', date: '2026-11-30' };
  const envelope = JSON.stringify({
    choices: [
      {
        finish_reason: 'stop',
        message: {
          content: JSON.stringify({
            events: [
              {
                title: '班会',
                location: '文萃楼A101',
                start: '2026-12-01T19:00',
                duration_minutes: 60,
                deadline_date: null,
                deadline_time: null,
                evidence: '明晚19:00在文萃楼A101开班会，时长60分钟',
                kind: 'event',
              },
              {
                title: '提交实验报告',
                location: '',
                start: null,
                duration_minutes: null,
                deadline_date: '2026-12-04',
                deadline_time: null,
                evidence: '本周五前提交实验报告',
                kind: 'deadline',
              },
            ],
          }),
        },
      },
    ],
  });
  const items = MessageJsonCodec.decodeEnvelope(envelope, input);
  assert.equal(items.length, 2);
  assert.equal(items[0].kind, 'EVENT');
  assert.equal(items[1].kind, 'DEADLINE');
  assert.deepEqual(items[1].deadline, { date: '2026-12-04', time: null });

  assert.throws(() =>
    MessageJsonCodec.decode(
      JSON.stringify({
        events: [{ title: '伪造', location: '', start: null, duration_minutes: null, evidence: '不在原文中', kind: 'task' }],
      }),
      input
    )
  );
  assert.equal(containsSensitiveSecret('您的登录验证码是 123456'), true);
  assert.equal(containsSensitiveSecret('明天下午开组会'), false);
  assert.ok(nowShanghai().date.match(/^\d{4}-\d{2}-\d{2}$/));
});

test('exportCalendarIcs emits valid VCALENDAR with courses, events, and deadlines', () => {
  const settings = defaultSettings();
  const timetable = {
    semester: BitAcademicCalendar.defaultSemester(),
    courses: [{ id: 'c1', code: 'CS101', name: '程序设计', classNumber: '01' }],
    meetings: [{ id: 'r1', courseId: 'c1', teacher: '王老师', weekday: 2, firstPeriod: 1, lastPeriod: 2, weeks: [1, 2], location: '良乡校区理学楼B101' }],
  };
  const ics = exportCalendarIcs({
    timetable,
    events: [{ id: 'e1', title: '自习', location: '图书馆', start: '2026-09-21T19:00', durationMinutes: 60, repeat: { frequency: 'NONE', count: 1 } }],
    deadlines: [{ id: 'd1', title: '交报告', due: { date: '2026-09-25', time: '18:00' }, done: false }],
    settings,
  });
  assert.ok(ics.includes('BEGIN:VCALENDAR'));
  assert.ok(ics.includes('SUMMARY:程序设计'));
  assert.ok(ics.includes('SUMMARY:自习'));
  assert.ok(ics.includes('SUMMARY:[待办] 交报告'));
  assert.ok(ics.includes('TRIGGER:-PT30M'));
  assert.ok(ics.includes('END:VCALENDAR'));
});
