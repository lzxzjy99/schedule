import { BitAcademicCalendar, addDays, addMinutes, pad2, parseDateParts, parseDateTimeParts } from './bitCalendar.js';
import { expandEventOccurrences } from './eventRules.js';

function escapeIcsText(text) {
  return String(text || '')
    .replace(/\\/g, '\\\\')
    .replace(/;/g, '\\;')
    .replace(/,/g, '\\,')
    .replace(/\r?\n/g, '\\n');
}

function toIcsDateTime(dtStr) {
  const p = parseDateTimeParts(dtStr);
  if (!p) return '';
  return `${String(p.year).padStart(4, '0')}${pad2(p.month)}${pad2(p.day)}T${pad2(p.hour)}${pad2(p.minute)}00`;
}

function toIcsDate(dateStr) {
  const p = parseDateParts(dateStr);
  if (!p) return '';
  return `${String(p.year).padStart(4, '0')}${pad2(p.month)}${pad2(p.day)}`;
}

function foldLine(line) {
  if (line.length <= 72) return line;
  const parts = [];
  let i = 0;
  while (i < line.length) {
    parts.push((i === 0 ? '' : ' ') + line.slice(i, i + (i === 0 ? 72 : 71)));
    i += i === 0 ? 72 : 71;
  }
  return parts.join('\r\n');
}

export function exportCalendarIcs({ timetable, events = [], deadlines = [], settings }) {
  const lines = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//Qingke//BIT Schedule Web//ZH',
    'CALSCALE:GREGORIAN',
    'METHOD:PUBLISH',
    'X-WR-CALNAME:轻课·北理工',
    'X-WR-TIMEZONE:Asia/Shanghai',
  ];

  const courseLead = settings?.remindersEnabled ? settings.reminderMinutes : null;
  const eventLead = settings?.eventRemindersEnabled ? settings.eventReminderMinutes : null;

  if (timetable && Array.isArray(timetable.courses) && Array.isArray(timetable.meetings)) {
    const courseMap = new Map(timetable.courses.map((c) => [c.id, c]));
    for (const rule of timetable.meetings) {
      const course = courseMap.get(rule.courseId);
      const first = BitAcademicCalendar.periods[rule.firstPeriod - 1];
      const last = BitAcademicCalendar.periods[rule.lastPeriod - 1];
      if (!course || !first || !last) continue;

      for (const week of rule.weeks) {
        const monday = BitAcademicCalendar.monday(week, timetable.semester);
        const date = addDays(monday, rule.weekday - 1);
        const dtStart = `${date}T${first.start}`;
        const dtEnd = `${date}T${last.end}`;
        const descParts = [];
        if (rule.teacher) descParts.push(`教师：${rule.teacher}`);
        descParts.push(`第 ${week} 周 · 第${rule.firstPeriod}${rule.firstPeriod === rule.lastPeriod ? '' : `-${rule.lastPeriod}`}节`);
        if (course.code) descParts.push(`课程号：${course.code}${course.classNumber ? ` [${course.classNumber}]` : ''}`);

        lines.push('BEGIN:VEVENT');
        lines.push(`UID:course-${rule.id}-w${week}@qingke.bit`);
        lines.push(`DTSTART;TZID=Asia/Shanghai:${toIcsDateTime(dtStart)}`);
        lines.push(`DTEND;TZID=Asia/Shanghai:${toIcsDateTime(dtEnd)}`);
        lines.push(foldLine(`SUMMARY:${escapeIcsText(course.name)}`));
        if (rule.location) lines.push(foldLine(`LOCATION:${escapeIcsText(rule.location)}`));
        lines.push(foldLine(`DESCRIPTION:${escapeIcsText(descParts.join('\n'))}`));
        if (courseLead !== null && courseLead > 0) {
          lines.push('BEGIN:VALARM');
          lines.push(`TRIGGER:-PT${courseLead}M`);
          lines.push('ACTION:DISPLAY');
          lines.push(foldLine(`DESCRIPTION:${escapeIcsText(course.name)}`));
          lines.push('END:VALARM');
        }
        lines.push('END:VEVENT');
      }
    }
  }

  for (const event of events) {
    for (const occ of expandEventOccurrences(event)) {
      lines.push('BEGIN:VEVENT');
      lines.push(`UID:event-${occ.occurrenceId}@qingke.bit`);
      lines.push(`DTSTART;TZID=Asia/Shanghai:${toIcsDateTime(occ.start)}`);
      lines.push(`DTEND;TZID=Asia/Shanghai:${toIcsDateTime(occ.end)}`);
      lines.push(foldLine(`SUMMARY:${escapeIcsText(occ.title)}`));
      if (occ.location) lines.push(foldLine(`LOCATION:${escapeIcsText(occ.location)}`));
      if (eventLead !== null) {
        lines.push('BEGIN:VALARM');
        lines.push(eventLead === 0 ? 'TRIGGER:PT0S' : `TRIGGER:-PT${eventLead}M`);
        lines.push('ACTION:DISPLAY');
        lines.push(foldLine(`DESCRIPTION:${escapeIcsText(occ.title)}`));
        lines.push('END:VALARM');
      }
      lines.push('END:VEVENT');
    }
  }

  for (const task of deadlines) {
    if (task.done || !task.due?.date) continue;
    lines.push('BEGIN:VEVENT');
    lines.push(`UID:deadline-${task.id}@qingke.bit`);
    if (task.due.time) {
      const start = `${task.due.date}T${task.due.time}`;
      const end = addMinutes(start, 30);
      lines.push(`DTSTART;TZID=Asia/Shanghai:${toIcsDateTime(start)}`);
      lines.push(`DTEND;TZID=Asia/Shanghai:${toIcsDateTime(end)}`);
    } else {
      lines.push(`DTSTART;VALUE=DATE:${toIcsDate(task.due.date)}`);
      lines.push(`DTEND;VALUE=DATE:${toIcsDate(addDays(task.due.date, 1))}`);
    }
    lines.push(foldLine(`SUMMARY:${escapeIcsText(`[待办] ${task.title}`)}`));
    lines.push('END:VEVENT');
  }

  lines.push('END:VCALENDAR');
  return `${lines.join('\r\n')}\r\n`;
}
