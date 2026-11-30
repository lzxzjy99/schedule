import { BitAcademicCalendar, addDays, daysBetween, parseDateTimeParts } from './bitCalendar.js';

export class CompactTimetableAxis {
  constructor(slots = BitAcademicCalendar.slots) {
    this.slots = slots;
    this.rowCount = slots.length;
    this.boundaries = [];
    for (let row = 0; row <= this.rowCount; row++) {
      const prevEnd = row > 0 ? slots[row - 1].end : null;
      const nextStart = row < this.rowCount ? slots[row].start : null;
      const times = [];
      if (prevEnd) times.push(prevEnd);
      if (nextStart && nextStart !== prevEnd) times.push(nextStart);
      this.boundaries.push({ row, times });
    }
  }

  span(rule) {
    const first = this.slots.findIndex((s) => s.period === rule.firstPeriod);
    const last = this.slots.findIndex((s) => s.period === rule.lastPeriod);
    if (first < 0 || last < first) {
      throw new Error(`Invalid period span ${rule.firstPeriod}-${rule.lastPeriod}`);
    }
    return { firstRow: first, endRow: last + 1 };
  }

  position(minuteOfDay) {
    for (let row = 0; row < this.slots.length; row++) {
      const slot = this.slots[row];
      if (minuteOfDay <= slot.startMin) return row;
      if (minuteOfDay < slot.endMin) {
        return row + (minuteOfDay - slot.startMin) / (slot.endMin - slot.startMin);
      }
    }
    return this.rowCount;
  }
}

export function timetableHighlight(monday, now, axis = new CompactTimetableAxis()) {
  const day = daysBetween(monday, now.date);
  if (day < 0 || day > 6) return null;
  const minute = now.minuteOfDay;
  let activeRow = null;
  for (let i = 0; i < axis.slots.length; i++) {
    const s = axis.slots[i];
    if (minute >= s.startMin && minute < s.endMin) {
      activeRow = i;
      break;
    }
  }
  let breakBoundary = null;
  if (activeRow === null && minute >= axis.slots[0].startMin && minute < axis.slots[axis.slots.length - 1].endMin) {
    const idx = axis.slots.findIndex((s) => minute < s.startMin);
    if (idx > 0) breakBoundary = idx;
  }
  return { day, activeRow, breakBoundary };
}

export const TimetableLayout = {
  place(items) {
    const sorted = [...items].sort((a, b) => {
      if (a.start !== b.start) return a.start < b.start ? -1 : 1;
      if (a.end !== b.end) return a.end < b.end ? -1 : 1;
      return a.key < b.key ? -1 : a.key > b.key ? 1 : 0;
    });
    const result = [];
    let index = 0;
    while (index < sorted.length) {
      const group = [sorted[index++]];
      let groupEnd = group[0].end;
      while (index < sorted.length && sorted[index].start < groupEnd) {
        const next = sorted[index++];
        group.push(next);
        if (next.end > groupEnd) groupEnd = next.end;
      }
      const laneEnds = [];
      const placedInGroup = group.map((item) => {
        const free = laneEnds.findIndex((endTime) => endTime <= item.start);
        let lane;
        if (free < 0) {
          lane = laneEnds.length;
          laneEnds.push(item.end);
        } else {
          lane = free;
          laneEnds[free] = item.end;
        }
        return { item, lane };
      });
      const laneCount = laneEnds.length;
      for (const entry of placedInGroup) {
        result.push({ item: entry.item, lane: entry.lane, laneCount });
      }
    }
    return result;
  },
};

function eventSubtitle(event) {
  if (event.location && event.location.trim()) return event.location.trim();
  const s = parseDateTimeParts(event.start);
  const e = parseDateTimeParts(event.end);
  if (!s || !e) return '';
  return `${s.time}—${e.date > s.date ? '次日' : ''}${e.time}`;
}

export function hiddenBoardEvents(monday, events, axis = new CompactTimetableAxis()) {
  const weekStart = `${monday}T00:00`;
  const weekUntil = `${addDays(monday, 7)}T00:00`;
  const hidden = [];
  for (const event of events) {
    if (!(event.start < weekUntil && event.end > weekStart)) continue;
    let visible = false;
    for (let day = 0; day < 7; day++) {
      const date = addDays(monday, day);
      const from = `${date}T00:00`;
      const until = `${addDays(date, 1)}T00:00`;
      if (event.start < until && event.end > from) {
        const segStart = event.start > from ? event.start : from;
        const segEnd = event.end < until ? event.end : until;
        const startMin = parseDateTimeParts(segStart).minuteOfDay;
        const endMin = segEnd === until ? 1440 : parseDateTimeParts(segEnd).minuteOfDay;
        if (axis.position(endMin) > axis.position(startMin)) {
          visible = true;
          break;
        }
      }
    }
    if (!visible) hidden.push(event);
  }
  return hidden;
}

export function boardItems(monday, occurrences, events, axis = new CompactTimetableAxis()) {
  const placements = [];
  for (let day = 0; day < 7; day++) {
    const date = addDays(monday, day);
    const from = `${date}T00:00`;
    const until = `${addDays(date, 1)}T00:00`;

    const lessons = occurrences
      .filter((occ) => occ.start.slice(0, 10) === date)
      .map((occ) => {
        const span = axis.span(occ.rule);
        return {
          key: `course:${occ.rule.id}`,
          start: occ.start,
          end: occ.end,
          value: {
            kind: 'course',
            day,
            firstRow: span.firstRow,
            endRow: span.endRow,
            title: occ.course.name,
            subtitle: BitAcademicCalendar.compactLocation(occ.rule.location),
            course: occ,
            event: null,
          },
        };
      });

    const personal = [];
    for (const event of events) {
      if (!(event.start < until && event.end > from)) continue;
      const segStart = event.start > from ? event.start : from;
      const segEnd = event.end < until ? event.end : until;
      const startMin = parseDateTimeParts(segStart).minuteOfDay;
      const endMin = segEnd === until ? 1440 : parseDateTimeParts(segEnd).minuteOfDay;
      const firstRow = axis.position(startMin);
      const endRow = axis.position(endMin);
      if (endRow <= firstRow) continue;
      personal.push({
        key: `event:${event.occurrenceId || event.id}`,
        start: segStart,
        end: segEnd,
        value: {
          kind: 'event',
          day,
          firstRow,
          endRow,
          title: event.title,
          subtitle: eventSubtitle(event),
          course: null,
          event,
        },
      });
    }

    placements.push(...TimetableLayout.place([...lessons, ...personal]));
  }
  return placements;
}
