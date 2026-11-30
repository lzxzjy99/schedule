import { WebApi } from './api.js';
import {
  BitAcademicCalendar,
  DisplayTime,
  WEEKDAYS_SHORT,
  addDays,
  addMinutes,
  dayOfWeekIso,
  nowShanghai,
  pad2,
  previousOrSameMonday,
} from './domain/bitCalendar.js';
import {
  BitCourseParser,
  BitJsonCourseParser,
  RefreshPolicy,
  SemesterLabels,
  WeekPatternParser,
  isPlanValidForSave,
} from './domain/bitParsers.js';
import { randomId } from './domain/cryptoHash.js';
import {
  DeadlineRules,
  EventRules,
  MAX_REPEAT_COUNT,
  RepeatFrequencies,
  SETTINGS_ISSUE_TEXT,
  defaultSettings,
  eventSeriesBase,
  eventsInRange,
  repeatLabel,
  validateSettings,
} from './domain/eventRules.js';
import { exportCalendarIcs } from './domain/icsExport.js';
import { AI_ERROR_TEXT, MESSAGE_MAX_CHARS, MessageJsonCodec, containsSensitiveSecret } from './domain/messageCodec.js';
import {
  CompactTimetableAxis,
  boardItems,
  hiddenBoardEvents,
  timetableHighlight,
} from './domain/timetableLayout.js';
import { WebReminderManager } from './reminders.js';
import { AppStorage } from './storage.js';

const axis = new CompactTimetableAxis();
const appRoot = document.getElementById('app');
const toastRoot = document.getElementById('toast-root');

const state = {
  loaded: false,
  view: 'home', // 'home' | 'agenda' | 'inbox' | 'sync' | 'settings'
  agendaTab: 'TODAY', // 'TODAY' | 'WEEK' | 'DEADLINES'
  inboxTab: 'PENDING', // 'PENDING' | 'PASTE' | 'HISTORY'
  syncTab: 'BIT_AUTH', // 'BIT_AUTH' | 'OFFLINE_IMPORT'
  week: 1,
  settings: defaultSettings(),
  timetablesBySemester: {},
  events: [],
  deadlines: [],
  inbox: { batches: [], drafts: [] },
  aiConfig: { apiKey: '', defaultDuration: 45, relayUrl: '' },
  receipts: {},
  refreshStatus: { semesterId: '', outcome: 'NEVER', attemptedAt: null, succeededAt: null },
  syncMeta: { savedAccount: '', route: 'AUTO' },
  serverOnline: null,
  modal: null,
  // Draft inputs kept in memory while navigating screens
  inboxInput: { text: '', date: nowShanghai().date, busy: false, notice: '', abortController: null, expandedBatches: {}, expandedEvidence: {} },
  syncUi: {
    sessionId: null,
    account: '',
    password: '',
    rememberAccount: true,
    route: 'AUTO',
    step: 'FORM', // 'FORM' | 'CAPTCHA' | 'SMS' | 'PREVIEW'
    busy: false,
    progress: 0,
    stageText: '',
    error: '',
    imageDataUrl: '',
    captchaCode: '',
    maskedPhone: '',
    smsCode: '',
    trustDevice: true,
    preview: null, // { plan, semesterLabels, usedWebVpn }
    reviewedWarnings: false,
    showRaw: false,
    offlineText: '',
  },
  settingsDraft: null,
  settingsFeedback: null,
};

let toastTimer = null;
function showToast(msg) {
  toastRoot.innerHTML = '';
  const pill = document.createElement('div');
  pill.className = 'toast-pill';
  pill.textContent = msg;
  toastRoot.appendChild(pill);
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    toastRoot.innerHTML = '';
  }, 2400);
}

function escapeHtml(text) {
  return String(text ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function activeSemester() {
  return AppStorage.activeSemester(state.settings);
}

function activeTimetable() {
  return AppStorage.activeTimetable(state);
}

function currentWeekNumber() {
  const w = BitAcademicCalendar.weekOf(nowShanghai().date, activeSemester());
  return Math.max(1, Math.min(BitAcademicCalendar.MAX_SUPPORTED_WEEK, w));
}

function pendingInboxCount() {
  const pendingDrafts = state.inbox.drafts.filter((d) => !d.savedEventId && !d.ignored).length;
  const pendingBatches = state.inbox.batches.filter((b) => b.phase !== 'READY' && b.phase !== 'DISMISSED').length;
  return pendingDrafts + pendingBatches;
}

function applyTheme() {
  let theme = state.settings.theme || 'system';
  if (theme === 'system') {
    theme = globalThis.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light';
  }
  document.documentElement.dataset.theme = theme;
  const meta = document.querySelector('meta[name="theme-color"]');
  if (meta) meta.setAttribute('content', theme === 'dark' ? '#171f29' : '#344b71');
}

const reminderManager = new WebReminderManager({
  getState: () => ({
    settings: state.settings,
    activeTimetable: activeTimetable(),
    events: state.events,
    receipts: state.receipts,
  }),
  onReceiptsChanged: async (nextReceipts) => {
    state.receipts = nextReceipts;
    await AppStorage.saveReceipts(nextReceipts);
  },
  onUiUpdate: () => render(),
});

function createEl(tag, attrs = {}, children = []) {
  const el = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs)) {
    if (v === undefined || v === null) continue;
    if (k === 'className') el.className = v;
    else if (k === 'textContent') el.textContent = v;
    else if (k === 'innerHTML') el.innerHTML = v;
    else if (k === 'style' && typeof v === 'object') Object.assign(el.style, v);
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2).toLowerCase(), v);
    else if (k === 'checked' || k === 'disabled' || k === 'selected' || k === 'readOnly') el[k] = Boolean(v);
    else el.setAttribute(k, String(v));
  }
  for (const child of Array.isArray(children) ? children : [children]) {
    if (child !== null && child !== undefined && child !== false) {
      el.appendChild(typeof child === 'string' ? document.createTextNode(child) : child);
    }
  }
  return el;
}

function svgIcon(name) {
  const paths = {
    sync: '<path d="M20 9C18 3 9 2 5 8"/><path d="M20 4V9H15"/><path d="M4 15C6 21 15 22 19 16"/><path d="M4 20V15H9"/>',
    settings: '<path d="M5 4V20"/><path d="M12 4V20"/><path d="M19 4V20"/><path d="M2 9H8"/><path d="M9 15H15"/><path d="M16 8H22"/>',
    prev: '<path d="M14 6L8 12L14 18"/>',
    next: '<path d="M10 6L16 12L10 18"/>',
  };
  return `<svg viewBox="0 0 24 24" aria-hidden="true">${paths[name] || ''}</svg>`;
}

// ============================================================================
// HOME & ONE-SCREEN COMPACT TIMETABLE BOARD
// ============================================================================

let boardResizeObserver = null;

function renderHome() {
  const sem = activeSemester();
  const monday = BitAcademicCalendar.monday(state.week, sem);
  const now = nowShanghai();
  const saved = activeTimetable();
  const occurrences = saved ? BitAcademicCalendar.occurrences(saved, state.week) : [];
  const weekEvents = eventsInRange(state.events, `${monday}T00:00`, `${addDays(monday, 7)}T00:00`);
  const hiddenEvents = hiddenBoardEvents(monday, weekEvents, axis);
  const inCurrentWeek = now.date >= monday && now.date <= addDays(monday, 6);
  const inboxCount = pendingInboxCount();

  const topbar = createEl('header', { className: 'topbar' });
  const mainRow = createEl('div', { className: 'topbar-main' }, [
    createEl('div', { className: 'app-title' }, [
      '轻课',
      createEl('span', { className: 'app-title-tag', textContent: '北理工' }),
    ]),
    createEl(
      'button',
      {
        className: 'btn-text',
        onClick: () => {
          state.view = 'inbox';
          render();
        },
      },
      ['收件箱', inboxCount > 0 ? createEl('span', { className: 'badge', textContent: inboxCount > 99 ? '99+' : String(inboxCount) }) : null]
    ),
    createEl('button', {
      className: 'btn-tonal',
      textContent: '日程',
      onClick: () => {
        state.view = 'agenda';
        render();
      },
    }),
    createEl('button', {
      className: 'icon-btn',
      'aria-label': '同步课表',
      innerHTML: `${svgIcon('sync')}<span>同步</span>`,
      onClick: () => openSyncPage(),
    }),
    createEl('button', {
      className: 'icon-btn',
      'aria-label': '设置',
      innerHTML: `${svgIcon('settings')}<span>设置</span>`,
      onClick: () => openSettingsPage(),
    }),
  ]);
  topbar.appendChild(mainRow);

  const weekBar = createEl('div', { className: 'weekbar' }, [
    createEl('div', { className: 'week-meta' }, [
      createEl('div', { className: 'week-title', textContent: `第 ${state.week} 周` }),
      createEl('div', {
        className: 'week-sub',
        textContent: `${DisplayTime.dotDate(monday)}—${DisplayTime.dotDate(addDays(monday, 6))} · ${state.settings.academicYear} ${state.settings.term === 1 ? '秋' : '春'}`,
      }),
    ]),
    !inCurrentWeek
      ? createEl('button', {
          className: 'btn-text',
          textContent: '本周',
          onClick: () => {
            state.week = currentWeekNumber();
            render();
          },
        })
      : null,
    createEl('button', {
      className: 'icon-btn',
      'aria-label': '上一周',
      disabled: state.week <= 1,
      innerHTML: svgIcon('prev'),
      onClick: () => {
        if (state.week > 1) {
          state.week -= 1;
          render();
        }
      },
    }),
    createEl('button', {
      className: 'icon-btn',
      'aria-label': '下一周',
      disabled: state.week >= BitAcademicCalendar.MAX_SUPPORTED_WEEK,
      innerHTML: svgIcon('next'),
      onClick: () => {
        if (state.week < BitAcademicCalendar.MAX_SUPPORTED_WEEK) {
          state.week += 1;
          render();
        }
      },
    }),
  ]);
  topbar.appendChild(weekBar);

  const notices = createEl('div', { className: 'notice-stack' });
  if (reminderManager.isRinging()) {
    notices.appendChild(
      createEl('div', { className: 'ringing-banner' }, [
        createEl('span', { textContent: `正在提醒：${reminderManager.activeTitle || '课表/日程'}` }),
        createEl('button', {
          className: 'btn-primary',
          style: { padding: '5px 10px', fontSize: '12px' },
          textContent: '停止响铃',
          onClick: () => reminderManager.stopRinging(),
        }),
      ])
    );
  }
  if (!saved) {
    notices.appendChild(
      createEl('div', {
        className: 'notice-bar',
        textContent: '课表同步后会自动显示，也可点击空白格添加日程。',
      })
    );
  } else {
    const unarrangedCount = saved.courses.filter((c) => !saved.meetings.some((m) => m.courseId === c.id)).length;
    const reviewCount = saved.reviewNotes?.length || 0;
    if (unarrangedCount > 0 || reviewCount > 0) {
      notices.appendChild(
        createEl('button', {
          className: 'notice-action',
          textContent: `待核对 ${reviewCount} 条 · 无有效排课 ${unarrangedCount} 门（点击查看）`,
          onClick: () => {
            state.modal = { type: 'REVIEW_NOTES', saved };
            render();
          },
        })
      );
    }
  }
  if (hiddenEvents.length > 0) {
    notices.appendChild(
      createEl('button', {
        className: 'notice-action',
        textContent: `另有 ${hiddenEvents.length} 项日程不在课表主时段内（点击查看）`,
        onClick: () => {
          if (hiddenEvents.length === 1) {
            openEventEditor({ mode: 'EDIT', event: hiddenEvents[0] });
          } else {
            state.view = 'agenda';
            state.agendaTab = 'WEEK';
            render();
          }
        },
      })
    );
  }
  if (notices.childNodes.length > 0) topbar.appendChild(notices);

  const boardWrap = createEl('main', { className: 'board-wrap' });
  const boardEl = createEl('div', { className: 'board', id: 'timetable-board' });
  boardWrap.appendChild(boardEl);

  // Horizontal swipe gesture matching Android WeekSwipe (>=48px and |dx| > |dy|*1.25)
  let touchStart = null;
  let blockClickUntil = 0;
  boardWrap.addEventListener('touchstart', (e) => {
    if (e.touches.length !== 1) return;
    touchStart = { x: e.touches[0].clientX, y: e.touches[0].clientY };
  }, { passive: true });
  boardWrap.addEventListener('touchend', (e) => {
    if (!touchStart || e.changedTouches.length !== 1) return;
    const dx = e.changedTouches[0].clientX - touchStart.x;
    const dy = e.changedTouches[0].clientY - touchStart.y;
    touchStart = null;
    if (Math.abs(dx) >= 48 && Math.abs(dx) > Math.abs(dy) * 1.25) {
      blockClickUntil = Date.now() + 260;
      if (dx > 0 && state.week > 1) {
        state.week -= 1;
        render();
      } else if (dx < 0 && state.week < BitAcademicCalendar.MAX_SUPPORTED_WEEK) {
        state.week += 1;
        render();
      }
    }
  }, { passive: true });

  const container = createEl('div', { style: { display: 'flex', flexDirection: 'column', flex: 1, minHeight: 0 } }, [
    topbar,
    boardWrap,
  ]);

  const drawBoard = () => {
    const w = boardEl.clientWidth;
    const h = boardEl.clientHeight;
    if (w < 80 || h < 120) return;
    renderBoardGeometry(boardEl, w, h, monday, occurrences, weekEvents, () => Date.now() < blockClickUntil);
  };

  if (boardResizeObserver) boardResizeObserver.disconnect();
  boardResizeObserver = new ResizeObserver(drawBoard);
  boardResizeObserver.observe(boardEl);
  requestAnimationFrame(drawBoard);

  return container;
}

function renderBoardGeometry(boardEl, width, height, monday, occurrences, weekEvents, shouldSuppressClick) {
  boardEl.innerHTML = '';
  const now = nowShanghai();
  const highlight = timetableHighlight(monday, now, axis);
  const labelWidth = 24;
  const clockWidth = 36;
  const axisWidth = labelWidth + clockWidth;
  const dayWidth = Math.max(0, width - axisWidth) / 7;
  const headerHeight = 32;
  const top = headerHeight + 10;
  const bodyHeight = Math.max(0, height - top - 6);

  const lines = [];
  for (let r = 0; r <= axis.rowCount; r++) {
    lines.push(Math.round(top + (bodyHeight * r) / axis.rowCount));
  }
  const rowPos = (rowFloat) => {
    const idx = Math.max(0, Math.min(axis.rowCount, Math.floor(rowFloat)));
    if (idx === axis.rowCount) return lines[lines.length - 1];
    return Math.round(lines[idx] + (lines[idx + 1] - lines[idx]) * (rowFloat - idx));
  };

  // Highlight column & active slot
  if (highlight) {
    boardEl.appendChild(
      createEl('div', {
        className: 'board-today-col',
        style: {
          left: `${axisWidth + dayWidth * highlight.day}px`,
          top: `${lines[0]}px`,
          width: `${dayWidth}px`,
          height: `${lines[lines.length - 1] - lines[0]}px`,
        },
      })
    );
    if (highlight.activeRow !== null) {
      const r = highlight.activeRow;
      boardEl.appendChild(
        createEl('div', {
          className: 'board-active-row',
          style: {
            left: `${axisWidth + dayWidth * highlight.day}px`,
            top: `${lines[r]}px`,
            width: `${dayWidth}px`,
            height: `${lines[r + 1] - lines[r]}px`,
          },
        })
      );
    }
  }

  // Headers
  boardEl.appendChild(
    createEl('div', {
      className: 'board-header-cell',
      style: { left: '0px', width: `${labelWidth}px`, height: `${headerHeight}px` },
      textContent: '节次',
    })
  );
  boardEl.appendChild(
    createEl('div', {
      className: 'board-header-cell',
      style: { left: `${labelWidth}px`, width: `${clockWidth}px`, height: `${headerHeight}px` },
      textContent: '时刻',
    })
  );
  for (let d = 0; d < 7; d++) {
    const dateStr = addDays(monday, d);
    const isToday = highlight && highlight.day === d;
    boardEl.appendChild(
      createEl('div', {
        className: `board-header-cell ${isToday ? 'is-today' : ''}`,
        style: {
          left: `${axisWidth + dayWidth * d + 1}px`,
          width: `${Math.max(0, dayWidth - 2)}px`,
          height: `${headerHeight}px`,
        },
        textContent: `${WEEKDAYS_SHORT[d]}\n${DisplayTime.slashDate(dateStr)}`,
      })
    );
  }

  // SVG Grid lines (aligned identically with Compose Canvas)
  const svgNS = 'http://www.w3.org/2000/svg';
  const svg = document.createElementNS(svgNS, 'svg');
  svg.setAttribute('class', 'board-grid-svg');
  const gridColor = getComputedStyle(document.documentElement).getPropertyValue('--outline').trim() || '#dde2eb';
  const addLine = (x1, y1, x2, y2) => {
    const line = document.createElementNS(svgNS, 'line');
    line.setAttribute('x1', String(x1));
    line.setAttribute('y1', String(y1));
    line.setAttribute('x2', String(x2));
    line.setAttribute('y2', String(y2));
    line.setAttribute('stroke', gridColor);
    line.setAttribute('stroke-width', '1');
    line.setAttribute('stroke-opacity', '0.75');
    svg.appendChild(line);
  };
  const yStart = lines[0];
  const yBottom = lines[lines.length - 1];
  for (const x of [0, labelWidth, axisWidth]) addLine(x, yStart, x, yBottom);
  for (let d = 0; d <= 7; d++) addLine(axisWidth + dayWidth * d, yStart, axisWidth + dayWidth * d, yBottom);
  for (const b of axis.boundaries) {
    const y = lines[b.row];
    addLine(0, y, labelWidth, y);
    addLine(axisWidth - 1, y, width, y);
  }
  boardEl.appendChild(svg);

  // Slot labels (17 rows)
  axis.slots.forEach((slot, r) => {
    const isActive = highlight && highlight.activeRow === r;
    const rowH = lines[r + 1] - lines[r];
    boardEl.appendChild(
      createEl('div', {
        className: `board-slot-label ${isActive ? 'is-active' : ''}`,
        style: {
          top: `${lines[r]}px`,
          width: `${labelWidth}px`,
          height: `${rowH}px`,
          fontSize: `${Math.max(7, Math.min(10, rowH * 0.45))}px`,
        },
        textContent: slot.label,
      })
    );
  });

  // Boundary time labels
  const minRowH = Math.min(...lines.slice(1).map((y, idx) => y - lines[idx]));
  const clockFontSize = Math.max(6.5, Math.min(8.5, (minRowH / 2 - 2) * 0.92));
  for (const boundary of axis.boundaries) {
    boundary.times.forEach((timeVal, idx) => {
      let pos = 'center';
      if (boundary.row === 0) pos = 'below';
      else if (boundary.row === axis.rowCount) pos = 'above';
      else if (boundary.times.length === 1) pos = 'center';
      else pos = idx === 0 ? 'above' : 'below';

      const y = lines[boundary.row];
      let topPx = y - clockFontSize / 2;
      if (pos === 'above') topPx = y - clockFontSize - 1.5;
      else if (pos === 'below') topPx = y + 1.5;

      boardEl.appendChild(
        createEl('div', {
          className: 'board-time-label',
          style: {
            left: `${labelWidth}px`,
            width: `${clockWidth - 3}px`,
            top: `${topPx}px`,
            fontSize: `${clockFontSize}px`,
          },
          textContent: timeVal,
        })
      );
    });
  }

  // Empty tap targets
  for (let d = 0; d < 7; d++) {
    const dateStr = addDays(monday, d);
    axis.slots.forEach((slot, r) => {
      boardEl.appendChild(
        createEl('div', {
          className: 'board-empty-cell',
          'aria-label': `${dateStr} ${slot.start} 添加日程`,
          style: {
            left: `${axisWidth + dayWidth * d}px`,
            top: `${lines[r]}px`,
            width: `${dayWidth}px`,
            height: `${lines[r + 1] - lines[r]}px`,
          },
          onClick: () => {
            if (shouldSuppressClick()) return;
            const duration = slot.endMin - slot.startMin;
            openEventEditor({
              mode: 'NEW',
              event: {
                id: randomId(),
                title: '',
                location: '',
                start: `${dateStr}T${slot.start}`,
                durationMinutes: duration,
                revision: 0,
                repeat: { frequency: 'NONE', count: 1 },
              },
            });
          },
        })
      );
    });
  }

  // Placed courses & personal events
  const placements = boardItems(monday, occurrences, weekEvents, axis);
  for (const placed of placements) {
    const item = placed.item.value;
    const laneW = dayWidth / placed.laneCount;
    const topPx = rowPos(item.firstRow);
    const botPx = rowPos(item.endRow);
    const cardH = Math.max(12, botPx - topPx);

    let innerClass = 'board-card-inner ';
    if (cardH < 44) {
      innerClass += 'is-compact ';
    }
    if (item.kind === 'event') {
      innerClass += 'is-event';
    } else {
      const idStr = item.course.course.id;
      let hash = 0;
      for (let i = 0; i < idStr.length; i++) hash = (hash * 31 + idStr.charCodeAt(i)) | 0;
      innerClass += `tone-${(hash >>> 1) % 3}`;
    }

    const card = createEl(
      'div',
      {
        className: 'board-card',
        style: {
          left: `${axisWidth + dayWidth * item.day + laneW * placed.lane}px`,
          top: `${topPx}px`,
          width: `${laneW}px`,
          height: `${cardH}px`,
        },
        onClick: (e) => {
          e.stopPropagation();
          if (shouldSuppressClick()) return;
          if (item.course) {
            state.modal = { type: 'COURSE_DETAIL', occurrence: item.course };
            render();
          } else if (item.event) {
            openEventEditor({ mode: 'EDIT', event: item.event });
          }
        },
      },
      [
        createEl('div', { className: innerClass }, [
          createEl('div', { className: 'board-card-title', textContent: item.title }),
          item.subtitle && cardH >= 24
            ? createEl('div', { className: 'board-card-sub', textContent: item.subtitle })
            : null,
        ]),
      ]
    );
    boardEl.appendChild(card);
  }

  // Current time marker over cards
  if (highlight) {
    if (highlight.activeRow !== null) {
      const r = highlight.activeRow;
      boardEl.appendChild(
        createEl('div', {
          className: 'board-time-marker',
          style: {
            left: `${axisWidth + dayWidth * highlight.day}px`,
            top: `${lines[r]}px`,
            width: `${dayWidth}px`,
            height: `${lines[r + 1] - lines[r]}px`,
          },
        })
      );
    } else if (highlight.breakBoundary !== null) {
      const y = lines[highlight.breakBoundary];
      boardEl.appendChild(
        createEl('div', {
          className: 'board-break-marker',
          style: {
            left: `${axisWidth + dayWidth * highlight.day}px`,
            top: `${y - 1}px`,
            width: `${dayWidth}px`,
          },
        })
      );
    }
  }
}

// ============================================================================
// AGENDA (TODAY / WEEK / DEADLINES)
// ============================================================================

function renderAgenda() {
  const now = nowShanghai();
  const sem = activeSemester();
  const monday = BitAcademicCalendar.monday(state.week, sem);
  const inCurrentWeek = now.date >= monday && now.date <= addDays(monday, 6);
  const weekly = state.agendaTab === 'WEEK';

  const header = createEl('div', {}, [
    createEl('div', { className: 'subpage-bar' }, [
      createEl('button', {
        className: 'btn-text',
        textContent: '← 返回',
        onClick: () => {
          state.view = 'home';
          render();
        },
      }),
      createEl('div', { className: 'subpage-title', textContent: '日程' }),
      createEl('button', {
        className: 'btn-text',
        textContent: '消息收件箱',
        onClick: () => {
          state.view = 'inbox';
          render();
        },
      }),
    ]),
    createEl('div', { className: 'tabs' }, [
      createEl('button', {
        className: `tab-btn ${state.agendaTab === 'TODAY' ? 'is-active' : ''}`,
        textContent: '今天',
        onClick: () => {
          state.agendaTab = 'TODAY';
          render();
        },
      }),
      createEl('button', {
        className: `tab-btn ${state.agendaTab === 'WEEK' ? 'is-active' : ''}`,
        textContent: inCurrentWeek ? '本周' : `第 ${state.week} 周`,
        onClick: () => {
          state.agendaTab = 'WEEK';
          render();
        },
      }),
      createEl('button', {
        className: `tab-btn ${state.agendaTab === 'DEADLINES' ? 'is-active' : ''}`,
        textContent: '截止待办',
        onClick: () => {
          state.agendaTab = 'DEADLINES';
          render();
        },
      }),
    ]),
  ]);

  const body = createEl('div', { className: 'scroll-body' });

  if (state.agendaTab === 'DEADLINES') {
    body.appendChild(
      createEl('div', { className: 'row-between' }, [
        createEl('span', { className: 'helper', textContent: '按截止时间排序' }),
        createEl('button', {
          className: 'btn-primary',
          textContent: '＋ 新建待办',
          onClick: () => openDeadlineEditor({ mode: 'NEW', task: { id: randomId(), title: '', due: { date: now.date, time: null }, done: false, revision: 0 } }),
        }),
      ])
    );

    const sorted = [...state.deadlines].sort((a, b) => {
      const ka = `${a.due.date}T${a.due.time || '23:59'}`;
      const kb = `${b.due.date}T${b.due.time || '23:59'}`;
      return ka < kb ? -1 : ka > kb ? 1 : a.title.localeCompare(b.title, 'zh-CN');
    });
    const pending = sorted.filter((t) => !t.done);
    const done = sorted.filter((t) => t.done);

    if (pending.length === 0) {
      body.appendChild(
        createEl('div', { className: 'empty-state', textContent: done.length === 0 ? '还没有截止待办' : '待办都已完成' })
      );
    } else {
      pending.forEach((task) => body.appendChild(renderDeadlineRow(task, now)));
    }

    if (done.length > 0) {
      body.appendChild(createEl('div', { className: 'helper', style: { marginTop: '8px' }, textContent: `已完成（${done.length}）` }));
      done.forEach((task) => body.appendChild(renderDeadlineRow(task, now)));
    }
  } else {
    const firstDate = weekly ? monday : now.date;
    const endDate = addDays(firstDate, weekly ? 7 : 1);
    const list = eventsInRange(state.events, `${firstDate}T00:00`, `${endDate}T00:00`);

    body.appendChild(
      createEl('div', { className: 'row-between' }, [
        createEl('div', {
          style: { fontSize: '15px', fontWeight: 600 },
          textContent: weekly
            ? `${DisplayTime.date(monday)}—${DisplayTime.date(addDays(endDate, -1))}`
            : DisplayTime.date(now.date),
        }),
        createEl('button', {
          className: 'btn-primary',
          textContent: '＋ 新建',
          onClick: () => {
            const nextMin = Math.ceil((now.minute + 1) / 15) * 15;
            const start =
              now.date >= firstDate && now.date < endDate
                ? addMinutes(`${now.date}T${pad2(now.hour)}:${pad2(now.minute)}`, nextMin - now.minute)
                : `${firstDate}T09:00`;
            openEventEditor({
              mode: 'NEW',
              event: {
                id: randomId(),
                title: '',
                location: '',
                start,
                durationMinutes: 45,
                revision: 0,
                repeat: { frequency: 'NONE', count: 1 },
              },
            });
          },
        }),
      ])
    );

    if (list.length === 0) {
      body.appendChild(
        createEl('div', { className: 'empty-state', textContent: weekly ? '这周还没有日程' : '今天还没有日程' })
      );
    } else {
      let lastDay = null;
      for (const ev of list) {
        const dayKey = ev.start.slice(0, 10) < firstDate ? firstDate : ev.start.slice(0, 10);
        if (weekly && dayKey !== lastDay) {
          lastDay = dayKey;
          body.appendChild(
            createEl('div', {
              className: 'section-title',
              style: { fontSize: '13px', marginTop: '4px' },
              textContent: `${DisplayTime.date(dayKey)} ${WEEKDAYS_SHORT[dayOfWeekIso(dayKey) - 1]}`,
            })
          );
        }
        const active = now.dateTime >= ev.start && now.dateTime < ev.end;
        const elapsed = now.dateTime >= ev.end;
        body.appendChild(
          createEl(
            'div',
            {
              className: `card-soft ${active ? 'card-active' : ''}`,
              style: { cursor: 'pointer' },
              onClick: () => openEventEditor({ mode: 'EDIT', event: ev }),
            },
            [
              createEl('div', { className: 'row-between' }, [
                createEl('strong', { textContent: ev.title }),
                active || elapsed
                  ? createEl('span', { className: 'helper', textContent: active ? '进行中' : '已结束' })
                  : null,
              ]),
              createEl('div', { className: 'helper', textContent: DisplayTime.range(ev.start, ev.end) }),
              ev.repeat?.frequency && ev.repeat.frequency !== 'NONE'
                ? createEl('div', { className: 'helper', textContent: `${repeatLabel(ev.repeat.frequency)} · 共 ${ev.repeat.count} 次` })
                : null,
              ev.location ? createEl('div', { className: 'helper', textContent: ev.location }) : null,
            ]
          )
        );
      }
    }
  }

  return createEl('div', { className: 'subpage' }, [header, body]);
}

function renderDeadlineRow(task, now) {
  const overdue = !task.done && DeadlineRules.hasPassed(task.due, now);
  const dueText = task.due.time ? DisplayTime.dateTime(`${task.due.date}T${task.due.time}`, true) : DisplayTime.date(task.due.date, true);
  return createEl('div', { className: 'deadline-row' }, [
    createEl('input', {
      type: 'checkbox',
      className: 'deadline-check',
      checked: task.done,
      'aria-label': task.done ? `重新打开 ${task.title}` : `完成 ${task.title}`,
      onChange: async (e) => {
        const checked = e.target.checked;
        state.deadlines = state.deadlines.map((t) =>
          t.id === task.id ? { ...t, done: checked, revision: (t.revision || 0) + 1 } : t
        );
        await AppStorage.saveDeadlines(state.deadlines);
        render();
      },
    }),
    createEl(
      'div',
      {
        className: 'deadline-main',
        onClick: () => openDeadlineEditor({ mode: 'EDIT', task }),
      },
      [
        createEl('div', {
          className: task.done ? 'deadline-done' : '',
          style: { fontWeight: 600 },
          textContent: task.title,
        }),
        createEl('div', {
          className: overdue ? 'error-text' : 'helper',
          style: { fontSize: '12px' },
          textContent: `${overdue ? '已逾期 · ' : '截止 · '}${dueText}`,
        }),
      ]
    ),
  ]);
}

// ============================================================================
// MESSAGE INBOX & AI EXTRACTION
// ============================================================================

function renderInbox() {
  const inboxState = state.inboxInput;
  const pendingDrafts = state.inbox.drafts.filter((d) => !d.savedEventId && !d.ignored);
  const batchMap = new Map(state.inbox.batches.map((b) => [b.id, b]));
  const waitingBatches = state.inbox.batches.filter((b) => b.phase !== 'READY' && b.phase !== 'DISMISSED');

  const header = createEl('div', {}, [
    createEl('div', { className: 'subpage-bar' }, [
      createEl('button', {
        className: 'btn-text',
        textContent: '← 返回',
        onClick: () => {
          state.view = 'home';
          render();
        },
      }),
      createEl('div', { className: 'subpage-title', textContent: '消息收件箱' }),
      createEl('button', {
        className: 'btn-text',
        textContent: 'AI 设置',
        disabled: inboxState.busy,
        onClick: () => {
          state.modal = {
            type: 'AI_SETTINGS',
            apiKey: '',
            defaultDuration: String(state.aiConfig.defaultDuration || 45),
            error: '',
          };
          render();
        },
      }),
    ]),
    createEl('div', { className: 'tabs' }, [
      createEl('button', {
        className: `tab-btn ${state.inboxTab === 'PENDING' ? 'is-active' : ''}`,
        onClick: () => {
          state.inboxTab = 'PENDING';
          render();
        },
      }, [
        '待处理',
        pendingInboxCount() > 0 ? createEl('span', { className: 'badge', textContent: String(pendingInboxCount()) }) : null,
      ]),
      createEl('button', {
        className: `tab-btn ${state.inboxTab === 'PASTE' ? 'is-active' : ''}`,
        textContent: '粘贴识别',
        onClick: () => {
          state.inboxTab = 'PASTE';
          render();
        },
      }),
      createEl('button', {
        className: `tab-btn ${state.inboxTab === 'HISTORY' ? 'is-active' : ''}`,
        textContent: '记录',
        onClick: () => {
          state.inboxTab = 'HISTORY';
          render();
        },
      }),
    ]),
  ]);

  const body = createEl('div', { className: 'scroll-body' });

  if (inboxState.busy) {
    body.appendChild(
      createEl('div', { className: 'card' }, [
        createEl('div', { className: 'progress-bar' }, [createEl('div', { className: 'progress-fill', style: { width: '65%' } })]),
        createEl('div', { className: 'row-between' }, [
          createEl('span', { textContent: '正在识别消息为日程草稿…' }),
          createEl('button', {
            className: 'btn-text',
            textContent: '取消',
            onClick: () => {
              inboxState.abortController?.abort();
            },
          }),
        ]),
      ])
    );
  }
  if (inboxState.notice) {
    body.appendChild(createEl('div', { className: 'helper', textContent: inboxState.notice }));
  }

  if (state.inboxTab === 'PENDING') {
    if (pendingDrafts.length === 0 && waitingBatches.length === 0 && !inboxState.busy) {
      body.appendChild(
        createEl('div', { className: 'empty-state' }, [
          createEl('div', { textContent: '暂时没有待处理草稿' }),
          createEl('button', {
            className: 'btn-primary',
            textContent: '去粘贴消息识别',
            onClick: () => {
              state.inboxTab = 'PASTE';
              render();
            },
          }),
        ])
      );
    }

    pendingDrafts
      .sort((a, b) => (batchMap.get(b.batchId)?.createdAt || 0) - (batchMap.get(a.batchId)?.createdAt || 0))
      .forEach((draft) => body.appendChild(renderDraftCard(draft, batchMap.get(draft.batchId))));

    waitingBatches.forEach((batch) => {
      body.appendChild(
        createEl('div', { className: 'card' }, [
          createEl('div', { className: 'row-between' }, [
            createEl('strong', { textContent: batch.phase === 'PROCESSING' ? '上次识别未完成' : AI_ERROR_TEXT[batch.error] || '识别失败' }),
            createEl('span', { className: 'helper', textContent: batch.date }),
          ]),
          createEl('div', { className: 'helper', textContent: batch.text.slice(0, 120) + (batch.text.length > 120 ? '…' : '') }),
          createEl('div', { className: 'row-between' }, [
            createEl('button', {
              className: 'btn-text btn-danger',
              textContent: '忽略',
              disabled: inboxState.busy,
              onClick: async () => {
                state.inbox.batches = state.inbox.batches.map((b) =>
                  b.id === batch.id ? { ...b, phase: 'DISMISSED' } : b
                );
                await AppStorage.saveInbox(state.inbox);
                render();
              },
            }),
            createEl('button', {
              className: 'btn-tonal',
              textContent: '重新识别',
              disabled: inboxState.busy,
              onClick: () => runAiExtract(batch.text, batch.date),
            }),
          ]),
        ])
      );
    });
  } else if (state.inboxTab === 'PASTE') {
    body.appendChild(
      createEl('div', { className: 'card' }, [
        createEl('div', { style: { fontSize: '17px', fontWeight: 600 }, textContent: '把消息变成日程' }),
        createEl('div', { className: 'helper', textContent: '粘贴通知文字。识别仅生成草稿，核对后再加入课表或待办。' }),
        createEl('div', { className: 'field' }, [
          createEl('div', { className: 'row-between' }, [
            createEl('span', { className: 'field-label', textContent: '消息内容' }),
            createEl('button', {
              className: 'btn-text',
              style: { padding: '2px 6px', fontSize: '12px' },
              textContent: '从剪贴板粘贴',
              disabled: inboxState.busy,
              onClick: async () => {
                try {
                  const clip = await navigator.clipboard.readText();
                  if (!clip.trim()) showToast('剪贴板为空');
                  else {
                    inboxState.text = clip.slice(0, MESSAGE_MAX_CHARS);
                    render();
                  }
                } catch {
                  showToast('请长按输入框手动粘贴');
                }
              },
            }),
          ]),
          createEl('textarea', {
            className: 'textarea',
            placeholder: '例如：明晚7点在理学楼B201开课题组例会，约1小时；本周五前提交实验报告。',
            value: inboxState.text,
            disabled: inboxState.busy,
            maxLength: MESSAGE_MAX_CHARS,
            onInput: (e) => {
              inboxState.text = e.target.value;
              const counter = document.getElementById('msg-char-count');
              if (counter) counter.textContent = `${inboxState.text.length} / ${MESSAGE_MAX_CHARS}`;
            },
          }),
          createEl('div', { id: 'msg-char-count', className: 'helper', textContent: `${inboxState.text.length} / ${MESSAGE_MAX_CHARS}` }),
        ]),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '消息日期（年-月-日）' }),
          createEl('input', {
            type: 'date',
            className: 'input',
            value: inboxState.date,
            disabled: inboxState.busy,
            onChange: (e) => {
              inboxState.date = e.target.value;
            },
          }),
          createEl('div', { className: 'helper', textContent: '“明天”“本周五”等按此日期和北京时间理解。' }),
        ]),
        createEl('div', { className: 'helper', textContent: '点击识别会将上面的文字和日期发送给 DeepSeek（使用你自己的 API 额度，密钥仅保存于本机浏览器）。' }),
        createEl('button', {
          className: 'btn-primary btn-full',
          textContent: '识别为日程草稿',
          disabled: inboxState.busy,
          onClick: () => runAiExtract(inboxState.text, inboxState.date),
        }),
      ])
    );
  } else {
    const history = state.inbox.drafts
      .filter((d) => d.ignored || d.savedEventId)
      .sort((a, b) => (batchMap.get(b.batchId)?.createdAt || 0) - (batchMap.get(a.batchId)?.createdAt || 0));
    const emptyBatches = state.inbox.batches.filter(
      (b) => (b.phase === 'READY' || b.phase === 'DISMISSED') && !state.inbox.drafts.some((d) => d.batchId === b.id)
    );
    if (history.length === 0 && emptyBatches.length === 0) {
      body.appendChild(createEl('div', { className: 'empty-state', textContent: '还没有处理记录' }));
    } else {
      history.forEach((draft) => body.appendChild(renderDraftCard(draft, batchMap.get(draft.batchId))));
      emptyBatches.forEach((b) =>
        body.appendChild(
          createEl('div', { className: 'card' }, [
            createEl('strong', { textContent: b.phase === 'DISMISSED' ? '已忽略消息' : '未识别到可安排事项' }),
            createEl('div', { className: 'helper', textContent: `消息日期 ${b.date}` }),
            createEl('div', { className: 'raw-pre', textContent: b.text }),
          ])
        )
      );
      body.appendChild(
        createEl('button', {
          className: 'btn-outline btn-danger',
          textContent: '清除识别记录',
          onClick: async () => {
            if (!confirm('将删除本地消息原文和识别草稿，已加入的日程与待办保留。确认清除？')) return;
            state.inbox = { batches: [], drafts: [] };
            await AppStorage.saveInbox(state.inbox);
            showToast('识别记录已清除');
            render();
          },
        })
      );
    }
  }

  return createEl('div', { className: 'subpage' }, [header, body]);
}

function renderDraftCard(draft, batch) {
  const showEvidence = Boolean(state.inboxInput.expandedEvidence[draft.id]);
  const statusText = draft.savedEventId ? '已加入' : draft.ignored ? '已忽略' : '待确认';
  let timeLine = '';
  if (draft.kind === 'DEADLINE') {
    timeLine = draft.deadline
      ? `截止：${draft.deadline.time ? DisplayTime.dateTime(`${draft.deadline.date}T${draft.deadline.time}`, true) : DisplayTime.date(draft.deadline.date, true)}`
      : '截止日期待补充';
  } else {
    timeLine = draft.start
      ? `${DisplayTime.dateTime(draft.start)} · 时长 ${draft.duration} 分钟${draft.issues.includes('DEFAULT_DURATION') ? '（预设，可修改）' : ''}`
      : '开始时间待补充';
  }

  return createEl('div', { className: 'card' }, [
    createEl('div', { className: 'row-between' }, [
      createEl('strong', { textContent: draft.savedEventId ? `原识别：${draft.title}` : draft.title }),
      createEl('span', { className: 'helper', style: { color: 'var(--primary)', fontWeight: 600 }, textContent: statusText }),
    ]),
    !draft.savedEventId ? createEl('div', { style: { fontSize: '13px' }, textContent: timeLine }) : null,
    !draft.savedEventId && draft.location ? createEl('div', { className: 'helper', textContent: draft.location }) : null,
    draft.issues.includes('DEADLINE')
      ? createEl('div', { className: 'helper', textContent: '原文为截止要求，可加入「截止待办」。' })
      : null,
    createEl('div', { className: 'row-between' }, [
      createEl('button', {
        className: 'btn-text',
        style: { padding: '2px 4px', fontSize: '12px' },
        textContent: showEvidence ? '收起原文依据' : '查看原文依据',
        onClick: () => {
          state.inboxInput.expandedEvidence[draft.id] = !showEvidence;
          render();
        },
      }),
      batch ? createEl('span', { className: 'helper', textContent: `消息日期 ${batch.date}` }) : null,
    ]),
    showEvidence ? createEl('div', { className: 'raw-pre', textContent: draft.evidence }) : null,
    draft.savedEventId
      ? createEl('button', {
          className: 'btn-text',
          textContent: draft.savedEventId.startsWith('deadline:') ? '查看/修改待办' : '查看/修改日程',
          onClick: () => {
            if (draft.savedEventId.startsWith('deadline:')) {
              const found = state.deadlines.find((t) => t.id === draft.savedEventId);
              if (found) openDeadlineEditor({ mode: 'EDIT', task: found });
              else showToast('该待办已删除');
            } else {
              const found = state.events.find((e) => e.id === draft.savedEventId);
              if (found) openEventEditor({ mode: 'EDIT', event: found });
              else showToast('该日程已删除');
            }
          },
        })
      : !draft.ignored
        ? createEl('div', { className: 'row-between', style: { marginTop: '4px' } }, [
            createEl('button', {
              className: 'btn-text btn-danger',
              textContent: '忽略',
              onClick: async () => {
                state.inbox.drafts = state.inbox.drafts.map((d) =>
                  d.id === draft.id ? { ...d, ignored: true, revision: (d.revision || 0) + 1 } : d
                );
                await AppStorage.saveInbox(state.inbox);
                render();
              },
            }),
            createEl('button', {
              className: 'btn-tonal',
              textContent: draft.kind === 'DEADLINE' ? '加入待办' : '核对并加入日程',
              onClick: () => {
                if (draft.kind === 'DEADLINE') {
                  openDeadlineEditor({
                    mode: 'FROM_DRAFT',
                    draftId: draft.id,
                    task: {
                      id: `deadline:${draft.id}`,
                      title: draft.title,
                      due: draft.deadline || { date: batch?.date || nowShanghai().date, time: null },
                      done: false,
                      revision: 0,
                    },
                  });
                } else {
                  openEventEditor({
                    mode: 'FROM_DRAFT',
                    draftId: draft.id,
                    startConfirmed: Boolean(draft.start),
                    event: {
                      id: `message:${draft.id}`,
                      title: draft.title,
                      location: draft.location || '',
                      start: draft.start || `${batch?.date || nowShanghai().date}T09:00`,
                      durationMinutes: draft.duration || state.aiConfig.defaultDuration || 45,
                      revision: 0,
                      repeat: { frequency: 'NONE', count: 1 },
                    },
                  });
                }
              },
            }),
          ])
        : null,
  ]);
}

async function runAiExtract(rawText, dateStr) {
  const text = String(rawText || '').trim();
  if (!text || text.length > MESSAGE_MAX_CHARS || !dateStr) {
    state.inboxInput.notice = AI_ERROR_TEXT.INPUT;
    render();
    return;
  }
  if (!state.aiConfig.apiKey) {
    state.inboxInput.notice = AI_ERROR_TEXT.KEY_REQUIRED;
    render();
    return;
  }
  if (containsSensitiveSecret(text)) {
    if (!confirm('检测到这段消息包含验证码或密码相关内容，不建议发送到云端 AI。确认仍要发送识别吗？')) {
      return;
    }
  }

  // Reuse cached READY batch if identical text+date
  const existing = state.inbox.batches.find((b) => b.phase === 'READY' && b.text === text && b.date === dateStr);
  if (existing) {
    state.inboxInput.notice = '已复用相同内容的识别结果。';
    state.inboxTab = 'PENDING';
    render();
    return;
  }

  const batchId = randomId();
  const batch = {
    id: batchId,
    text,
    date: dateStr,
    createdAt: Date.now(),
    phase: 'PROCESSING',
    defaultDuration: state.aiConfig.defaultDuration || 45,
    error: null,
  };
  state.inbox.batches = [batch, ...state.inbox.batches.filter((b) => !(b.text === text && b.date === dateStr && b.phase !== 'READY'))];
  await AppStorage.saveInbox(state.inbox);

  const controller = new AbortController();
  state.inboxInput.busy = true;
  state.inboxInput.notice = '';
  state.inboxInput.abortController = controller;
  state.inboxTab = 'PENDING';
  render();

  try {
    const suggestions = await WebApi.extractMessages({
      apiKey: state.aiConfig.apiKey,
      input: { text, date: dateStr },
      relayUrl: state.aiConfig.relayUrl,
      signal: controller.signal,
    });
    const newDrafts = MessageJsonCodec.toDrafts(batchId, suggestions, batch.defaultDuration);
    state.inbox.batches = state.inbox.batches.map((b) => (b.id === batchId ? { ...b, phase: 'READY', error: null } : b));
    state.inbox.drafts = [...newDrafts, ...state.inbox.drafts];
    if (text === state.inboxInput.text.trim()) {
      state.inboxInput.text = '';
    }
    state.inboxInput.notice = newDrafts.length > 0 ? `已识别出 ${newDrafts.length} 条草稿，请核对后加入。` : '未识别到可安排的日程或待办。';
  } catch (err) {
    const issue = AI_ERROR_TEXT[err.message] ? err.message : 'NETWORK';
    state.inbox.batches = state.inbox.batches.map((b) =>
      b.id === batchId ? { ...b, phase: issue === 'CANCELLED' ? 'DISMISSED' : 'FAILED', error: issue } : b
    );
    state.inboxInput.notice = AI_ERROR_TEXT[issue];
  } finally {
    state.inboxInput.busy = false;
    state.inboxInput.abortController = null;
    await AppStorage.saveInbox(state.inbox);
    render();
  }
}

// ============================================================================
// BIT SCHOOL SYNC & OFFLINE IMPORT + PREVIEW
// ============================================================================

async function openSyncPage() {
  state.view = 'sync';
  state.syncUi.account = state.syncUi.account || state.syncMeta.savedAccount || '';
  state.syncUi.route = state.syncUi.route || state.syncMeta.route || 'AUTO';
  state.syncUi.error = '';
  render();
  const health = await WebApi.checkHealth(state.aiConfig.relayUrl);
  state.serverOnline = health.online;
  if (state.syncUi.step === 'FORM') {
    state.syncTab = health.online ? 'BIT_AUTH' : 'OFFLINE_IMPORT';
  }
  render();
}

function renderSync() {
  const s = state.syncUi;
  const sem = activeSemester();

  const header = createEl('div', {}, [
    createEl('div', { className: 'subpage-bar' }, [
      createEl('button', {
        className: 'btn-text',
        textContent: '← 返回',
        disabled: s.busy,
        onClick: async () => {
          if (s.sessionId) await WebApi.bitSessionCancel(state.aiConfig.relayUrl, s.sessionId);
          s.sessionId = null;
          s.step = 'FORM';
          s.preview = null;
          s.password = '';
          state.view = 'home';
          render();
        },
      }),
      createEl('div', { className: 'subpage-title', textContent: '导入北理工课表' }),
    ]),
    s.step !== 'PREVIEW'
      ? createEl('div', { className: 'tabs' }, [
          createEl('button', {
            className: `tab-btn ${state.syncTab === 'BIT_AUTH' ? 'is-active' : ''}`,
            textContent: '统一认证直连',
            disabled: s.busy,
            onClick: () => {
              state.syncTab = 'BIT_AUTH';
              render();
            },
          }),
          createEl('button', {
            className: `tab-btn ${state.syncTab === 'OFFLINE_IMPORT' ? 'is-active' : ''}`,
            textContent: '离线文本 / JSON 导入',
            disabled: s.busy,
            onClick: () => {
              state.syncTab = 'OFFLINE_IMPORT';
              render();
            },
          }),
        ])
      : null,
  ]);

  const body = createEl('div', { className: 'scroll-body' });

  if (s.step === 'PREVIEW' && s.preview) {
    renderSyncPreview(body, s.preview);
    return createEl('div', { className: 'subpage' }, [header, body]);
  }

  body.appendChild(
    createEl('div', { className: 'helper', textContent: `${sem.name} · 当前第 1 周周一 ${sem.weekOneMonday}` })
  );

  if (state.syncTab === 'BIT_AUTH') {
    if (state.serverOnline === false) {
      body.appendChild(
        createEl('div', { className: 'card-soft' }, [
          createEl('strong', { textContent: '未检测到本地/转发同步服务' }),
          createEl('div', {
            className: 'helper',
            textContent: '由于浏览器跨域与 Cookie 限制，直连北理工教务需要运行配套的 node server.mjs（或在「设置」填写自建同步服务地址）。你也可以直接使用右侧「离线文本 / JSON 导入」。',
          }),
        ])
      );
    }

    if (s.step === 'CAPTCHA') {
      body.appendChild(
        createEl('div', { className: 'card' }, [
          createEl('strong', { textContent: '学校要求图形验证码' }),
          createEl('div', { className: 'helper', textContent: '请输入北理工统一身份认证图形验证码：' }),
          createEl('div', { className: 'captcha-box' }, [
            createEl('img', { src: s.imageDataUrl, alt: '北理工图形验证码' }),
          ]),
          createEl('input', {
            className: 'input',
            placeholder: '输入图形验证码',
            value: s.captchaCode,
            disabled: s.busy,
            maxLength: 12,
            onInput: (e) => {
              s.captchaCode = e.target.value;
            },
          }),
          createEl('div', { className: 'row-between' }, [
            createEl('button', {
              className: 'btn-outline',
              textContent: '换一张',
              disabled: s.busy,
              onClick: handleRefreshCaptcha,
            }),
            createEl('button', {
              className: 'btn-primary',
              style: { flex: 1 },
              textContent: '提交并同步',
              disabled: s.busy,
              onClick: handleSubmitCaptcha,
            }),
          ]),
          createEl('button', {
            className: 'btn-text',
            textContent: '返回修改账号密码',
            disabled: s.busy,
            onClick: () => {
              s.step = 'FORM';
              s.error = '';
              render();
            },
          }),
        ])
      );
    } else if (s.step === 'SMS') {
      body.appendChild(
        createEl('div', { className: 'card' }, [
          createEl('strong', { textContent: '短信二次验证' }),
          createEl('div', { className: 'helper', textContent: `学校统一认证已向 ${s.maskedPhone} 发送短信验证码：` }),
          createEl('input', {
            className: 'input',
            type: 'tel',
            inputmode: 'numeric',
            placeholder: '输入短信验证码',
            value: s.smsCode,
            disabled: s.busy,
            maxLength: 8,
            onInput: (e) => {
              s.smsCode = e.target.value.replace(/\D+/g, '');
            },
          }),
          createEl('label', { className: 'switch-row' }, [
            createEl('span', { textContent: '信任此设备（减少后续短信验证）' }),
            createEl('input', {
              type: 'checkbox',
              className: 'switch',
              checked: s.trustDevice,
              disabled: s.busy,
              onChange: (e) => {
                s.trustDevice = e.target.checked;
              },
            }),
          ]),
          createEl('button', {
            className: 'btn-primary btn-full',
            textContent: '验证并读取课表',
            disabled: s.busy,
            onClick: handleSubmitSms,
          }),
          createEl('button', {
            className: 'btn-text',
            textContent: '返回修改账号密码',
            disabled: s.busy,
            onClick: () => {
              s.step = 'FORM';
              s.error = '';
              render();
            },
          }),
        ])
      );
    } else {
      body.appendChild(
        createEl('div', { className: 'card' }, [
          createEl('div', { className: 'helper', textContent: '直连 sso.bit.edu.cn / webvpn.bit.edu.cn 与教学中心接口，读取当前学期课表并自动校准第 1 周周一。密码仅在本轮登录内存中使用，不会落盘保存。' }),
          createEl('div', { className: 'field' }, [
            createEl('span', { className: 'field-label', textContent: '网络线路' }),
            createEl('div', { className: 'row-wrap' }, [
              ['AUTO', '自动'],
              ['CAMPUS', '校园网'],
              ['WEBVPN', '校外 WebVPN'],
            ].map(([val, label]) =>
              createEl('button', {
                className: `chip ${s.route === val ? 'is-selected' : ''}`,
                textContent: label,
                disabled: s.busy,
                onClick: () => {
                  s.route = val;
                  render();
                },
              })
            )),
          ]),
          createEl('div', { className: 'field' }, [
            createEl('label', { className: 'field-label', textContent: '学号' }),
            createEl('input', {
              className: 'input',
              placeholder: '请输入北理工学号',
              value: s.account,
              disabled: s.busy,
              autocomplete: 'username',
              onInput: (e) => {
                s.account = e.target.value;
              },
            }),
          ]),
          createEl('div', { className: 'field' }, [
            createEl('label', { className: 'field-label', textContent: '统一身份认证密码' }),
            createEl('input', {
              type: 'password',
              className: 'input',
              placeholder: '请输入密码',
              value: s.password,
              disabled: s.busy,
              autocomplete: 'current-password',
              onInput: (e) => {
                s.password = e.target.value;
              },
            }),
          ]),
          createEl('label', { className: 'switch-row' }, [
            createEl('span', { className: 'helper', textContent: '在本机浏览器记住学号（不保存密码）' }),
            createEl('input', {
              type: 'checkbox',
              className: 'switch',
              checked: s.rememberAccount,
              disabled: s.busy,
              onChange: (e) => {
                s.rememberAccount = e.target.checked;
              },
            }),
          ]),
          createEl('button', {
            className: 'btn-primary btn-full',
            textContent: s.busy ? '正在登录并读取课表…' : '登录并读取课表',
            disabled: s.busy || state.serverOnline === false,
            onClick: handleBitLogin,
          }),
        ])
      );
    }
  } else {
    body.appendChild(
      createEl('div', { className: 'card' }, [
        createEl('strong', { textContent: '粘贴教务接口 JSON 或课表文本' }),
        createEl('div', {
          className: 'helper',
          textContent: '支持粘贴教学中心 cxxszhxqkb.do 返回的完整 JSON，或从教学中心网页复制的课表文本（如“本MTH10013 数学分析I[01] / 教师 / 1-16周,星期一,第3节-第4节,良乡校区文萃楼F202”）。',
        }),
        createEl('textarea', {
          className: 'textarea',
          style: { minHeight: '140px' },
          placeholder: '在此粘贴 JSON 或课表文本…',
          value: s.offlineText,
          onInput: (e) => {
            s.offlineText = e.target.value;
          },
        }),
        createEl('button', {
          className: 'btn-primary btn-full',
          textContent: '解析并预览课表',
          onClick: handleOfflineParse,
        }),
      ])
    );
  }

  if (s.busy) {
    body.appendChild(
      createEl('div', { className: 'card-soft' }, [
        createEl('div', { className: 'helper', textContent: `${s.progress}% · ${s.stageText || '正在连接学校服务…'}` }),
        createEl('div', { className: 'progress-bar' }, [
          createEl('div', { className: 'progress-fill', style: { width: `${s.progress}%` } }),
        ]),
      ])
    );
  }
  if (s.error) {
    body.appendChild(createEl('div', { className: 'error-text', textContent: s.error }));
  }

  return createEl('div', { className: 'subpage' }, [header, body]);
}

function renderSyncPreview(body, preview) {
  const s = state.syncUi;
  const plan = preview.plan;
  const expectedTermLabel = `${state.settings.academicYear}-${state.settings.academicYear + 1}-${state.settings.term}`;
  const foundLabels = SemesterLabels.extract(preview.semesterLabels);
  const semesterMismatch = foundLabels && foundLabels.size > 0 && !foundLabels.has(`${state.settings.academicYear}-${state.settings.term}`);
  const semesterUnverified = preview.semesterLabels && (!foundLabels || foundLabels.size === 0);
  const validForSave = isPlanValidForSave(plan);
  const needsReview = semesterUnverified || plan.unresolved.length > 0 || plan.conflicts.length > 0;
  const courseMap = new Map(plan.courses.map((c) => [c.id, c]));

  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { style: { fontSize: '18px', fontWeight: 600 }, textContent: '导入预览' }),
      createEl('div', { className: 'helper', textContent: `读取到 ${plan.courses.length} 门课程 · ${plan.meetings.length} 条排课${preview.usedWebVpn ? '（校外 WebVPN）' : ''}` }),
      plan.calendarBeforeSync
        ? createEl('div', { className: 'success-text', textContent: `教务系统第 1 周周一为 ${plan.semester.weekOneMonday}，保存后将同步校准周次。` })
        : null,
      !validForSave ? createEl('div', { className: 'error-text', textContent: '暂无可保存的有效排课，请返回重新读取。' }) : null,
      semesterMismatch ? createEl('div', { className: 'error-text', textContent: `读取到的学期与当前设置（${expectedTermLabel}）不一致，请先调整学期设置。` }) : null,
      semesterUnverified ? createEl('div', { className: 'error-text', textContent: '未能确认网页学期，请核对下方课表属于当前学期后再勾选保存。' }) : null,
      needsReview
        ? createEl('div', {}, [
            createEl('div', { className: 'error-text', textContent: `待核对 ${plan.unresolved.length} 条 · 时间冲突 ${plan.conflicts.length} 处` }),
            createEl('label', { className: 'switch-row', style: { marginTop: '6px' } }, [
              createEl('span', { className: 'helper', textContent: '我已核对上述提示，同意保存已识别排课' }),
              createEl('input', {
                type: 'checkbox',
                className: 'switch',
                checked: s.reviewedWarnings,
                onChange: (e) => {
                  s.reviewedWarnings = e.target.checked;
                  render();
                },
              }),
            ]),
          ])
        : null,
      createEl('div', { className: 'row-between', style: { marginTop: '6px' } }, [
        createEl('button', {
          className: 'btn-outline',
          textContent: '返回重读',
          onClick: () => {
            s.step = 'FORM';
            s.preview = null;
            render();
          },
        }),
        createEl('button', {
          className: 'btn-primary',
          style: { flex: 1 },
          textContent: '保存课表',
          disabled: !validForSave || semesterMismatch || (needsReview && !s.reviewedWarnings),
          onClick: () => confirmSaveImportedPlan(preview),
        }),
      ]),
    ])
  );

  for (const course of plan.courses) {
    const rules = plan.meetings.filter((m) => m.courseId === course.id);
    body.appendChild(
      createEl('div', { className: 'card' }, [
        createEl('strong', { textContent: `${course.name}${course.code ? `（${course.code}${course.classNumber ? ` · ${course.classNumber}` : ''}）` : ''}` }),
        rules.length === 0
          ? createEl('div', { className: 'helper', textContent: '暂未查询到排课时间' })
          : createEl(
              'div',
              { style: { display: 'flex', flexDirection: 'column', gap: '6px' } },
              rules.map((r) =>
                createEl('div', { className: 'card-soft' }, [
                  createEl('div', { textContent: `${WEEKDAYS_SHORT[r.weekday - 1]} · ${BitAcademicCalendar.courseTimeRange(r)} · 第${r.firstPeriod}${r.firstPeriod === r.lastPeriod ? '' : `-${r.lastPeriod}`}节` }),
                  createEl('div', { className: 'helper', textContent: `${r.location} · ${WeekPatternParser.format(r.weeks)}` }),
                  r.teacher ? createEl('div', { className: 'helper', textContent: `教师：${r.teacher}` }) : null,
                ])
              )
            ),
      ])
    );
  }

  for (const u of plan.unresolved) {
    body.appendChild(
      createEl('div', { className: 'card' }, [
        createEl('div', { className: 'error-text', textContent: `未完整识别（${u.issue}）` }),
        createEl('div', { className: 'raw-pre', textContent: u.text }),
      ])
    );
  }

  for (const [a, b] of plan.conflicts) {
    const common = a.weeks.filter((w) => b.weeks.includes(w));
    body.appendChild(
      createEl('div', { className: 'error-text', textContent: `冲突：${courseMap.get(a.courseId)?.name || ''} / ${courseMap.get(b.courseId)?.name || ''} · ${WEEKDAYS_SHORT[a.weekday - 1]} · 第 ${common.join(',')} 周` })
    );
  }

  body.appendChild(
    createEl('button', {
      className: 'btn-text',
      textContent: s.showRaw ? '收起原始内容' : '查看原始内容',
      onClick: () => {
        s.showRaw = !s.showRaw;
        render();
      },
    })
  );
  if (s.showRaw) {
    body.appendChild(
      createEl('div', {
        className: 'raw-pre',
        textContent: (plan.snapshot?.rows || []).map((r) => r.filter(Boolean).join('\n')).join('\n---\n'),
      })
    );
  }
}

async function applySyncStepResponse(resp) {
  const s = state.syncUi;
  if (resp.sessionId) s.sessionId = resp.sessionId;
  if (resp.status === 'CAPTCHA') {
    s.step = 'CAPTCHA';
    s.imageDataUrl = resp.imageDataUrl;
    s.captchaCode = '';
    s.error = '';
    s.progress = 55;
    s.stageText = '等待输入图形验证码';
  } else if (resp.status === 'SMS') {
    s.step = 'SMS';
    s.maskedPhone = resp.maskedPhone;
    s.smsCode = '';
    s.error = '';
    s.progress = 65;
    s.stageText = '等待短信二次验证';
  } else if (resp.status === 'SUCCESS') {
    s.password = '';
    s.progress = 90;
    s.stageText = '正在核对课表…';
    if (s.rememberAccount) {
      state.syncMeta = { savedAccount: s.account.trim(), route: s.route };
      await AppStorage.saveSyncMeta(state.syncMeta);
    } else {
      state.syncMeta = { savedAccount: '', route: s.route };
      await AppStorage.saveSyncMeta(state.syncMeta);
    }

    const previous = activeTimetable();
    const decision = RefreshPolicy.decide(previous, resp.plan);
    if (decision === 'UNCHANGED') {
      if (resp.plan.calendarBeforeSync) {
        state.settings = { ...state.settings, weekOneMonday: resp.plan.semester.weekOneMonday, revision: state.settings.revision + 1 };
        await AppStorage.saveSettings(state.settings);
      }
      state.refreshStatus = { semesterId: resp.plan.semester.id, outcome: 'UNCHANGED', attemptedAt: Date.now(), succeededAt: Date.now() };
      await AppStorage.saveRefreshStatus(state.refreshStatus);
      s.step = 'FORM';
      s.preview = null;
      state.view = 'home';
      showToast('同步成功，课表已是最新');
    } else if (decision === 'APPLY' && SemesterLabels.matches(resp.semesterLabels, state.settings)) {
      await persistImportedPlan(resp.plan, false);
      s.step = 'FORM';
      s.preview = null;
      state.view = 'home';
      state.week = currentWeekNumber();
      showToast('课表已同步并更新');
    } else {
      s.step = 'PREVIEW';
      s.preview = { plan: resp.plan, semesterLabels: resp.semesterLabels, usedWebVpn: resp.usedWebVpn };
      s.reviewedWarnings = false;
      s.showRaw = false;
      s.error = '';
    }
  } else {
    s.error = resp.message || '同步失败，请重试';
  }
}

async function handleBitLogin() {
  const s = state.syncUi;
  if (!s.account.trim() || !s.password) {
    s.error = '请输入学号和密码';
    render();
    return;
  }
  s.busy = true;
  s.error = '';
  s.progress = 25;
  s.stageText = '正在连接北理工统一身份认证…';
  render();
  try {
    const resp = await WebApi.bitLogin(state.aiConfig.relayUrl, {
      sessionId: s.sessionId,
      account: s.account.trim(),
      password: s.password,
      route: s.route,
      settings: state.settings,
    });
    await applySyncStepResponse(resp);
  } catch (err) {
    s.error = err.message || '网络请求失败';
  } finally {
    s.busy = false;
    render();
  }
}

async function handleRefreshCaptcha() {
  const s = state.syncUi;
  s.busy = true;
  s.error = '';
  render();
  try {
    const resp = await WebApi.bitCaptchaRefresh(state.aiConfig.relayUrl, s.sessionId);
    await applySyncStepResponse(resp);
  } catch (err) {
    s.error = err.message || '刷新验证码失败';
  } finally {
    s.busy = false;
    render();
  }
}

async function handleSubmitCaptcha() {
  const s = state.syncUi;
  if (!s.captchaCode.trim()) {
    s.error = '请输入图形验证码';
    render();
    return;
  }
  s.busy = true;
  s.error = '';
  s.progress = 70;
  s.stageText = '正在提交验证码并读取课表…';
  render();
  try {
    const resp = await WebApi.bitCaptchaSubmit(state.aiConfig.relayUrl, s.sessionId, s.captchaCode.trim());
    await applySyncStepResponse(resp);
  } catch (err) {
    s.error = err.message || '提交验证码失败';
  } finally {
    s.busy = false;
    render();
  }
}

async function handleSubmitSms() {
  const s = state.syncUi;
  if (!s.smsCode.trim()) {
    s.error = '请输入短信验证码';
    render();
    return;
  }
  s.busy = true;
  s.error = '';
  s.progress = 78;
  s.stageText = '正在校验短信验证码并读取课表…';
  render();
  try {
    const resp = await WebApi.bitSmsSubmit(state.aiConfig.relayUrl, s.sessionId, s.smsCode.trim(), s.trustDevice);
    await applySyncStepResponse(resp);
  } catch (err) {
    s.error = err.message || '提交短信验证码失败';
  } finally {
    s.busy = false;
    render();
  }
}

function handleOfflineParse() {
  const s = state.syncUi;
  s.error = '';
  const raw = s.offlineText.trim();
  if (!raw) {
    s.error = '请先粘贴 JSON 或课表文本';
    render();
    return;
  }
  const sem = activeSemester();
  try {
    let preview;
    if (raw.startsWith('{')) {
      const expectedTerm = `${state.settings.academicYear}-${state.settings.academicYear + 1}-${state.settings.term}`;
      preview = BitJsonCourseParser.parse(raw, sem, expectedTerm);
    } else {
      const plan = BitCourseParser.parsePastedTableText(raw, sem);
      preview = { plan, semesterLabels: [sem.name], usedWebVpn: false };
    }
    s.step = 'PREVIEW';
    s.preview = preview;
    s.reviewedWarnings = false;
    s.showRaw = false;
    render();
  } catch (err) {
    s.error = err.message || '无法识别输入内容';
    render();
  }
}

async function confirmSaveImportedPlan(preview) {
  const previous = activeTimetable();
  const nextIds = new Set(preview.plan.meetings.map((m) => m.id));
  const removed = (previous?.meetings || []).filter((m) => !nextIds.has(m.id)).length;
  if (previous) {
    const msg = `将替换「${preview.plan.semester.name}」已保存的学校课程（个人日程与待办保留）。${removed > 0 ? `\n注意：原课表中有 ${removed} 条排课将被移除。` : ''}`;
    if (!confirm(msg)) return;
  }
  await persistImportedPlan(preview.plan, true);
  state.syncUi.step = 'FORM';
  state.syncUi.preview = null;
  state.view = 'home';
  state.week = currentWeekNumber();
  showToast('课表已保存');
  render();
}

async function persistImportedPlan(plan, _explicit) {
  const prev = state.timetablesBySemester[plan.semester.id];
  const nextRev = (prev?.revision || 0) + 1;
  state.timetablesBySemester = {
    ...state.timetablesBySemester,
    [plan.semester.id]: {
      semester: plan.semester,
      courses: plan.courses,
      meetings: plan.meetings,
      revision: nextRev,
      reviewNotes: plan.unresolved.map((u) => u.text),
    },
  };
  await AppStorage.saveTimetables(state.timetablesBySemester);

  if (plan.calendarBeforeSync || plan.semester.weekOneMonday !== state.settings.weekOneMonday) {
    state.settings = {
      ...state.settings,
      weekOneMonday: plan.semester.weekOneMonday,
      revision: state.settings.revision + 1,
    };
    await AppStorage.saveSettings(state.settings);
  }
  state.refreshStatus = {
    semesterId: plan.semester.id,
    outcome: 'UPDATED',
    attemptedAt: Date.now(),
    succeededAt: Date.now(),
  };
  await AppStorage.saveRefreshStatus(state.refreshStatus);
}

// ============================================================================
// SETTINGS
// ============================================================================

function openSettingsPage() {
  state.view = 'settings';
  state.settingsDraft = {
    academicYear: String(state.settings.academicYear),
    term: state.settings.term,
    weekOneMonday: state.settings.weekOneMonday,
    presetsText: (state.settings.eventPresets || []).join('\n'),
    remindersEnabled: Boolean(state.settings.remindersEnabled),
    reminderMinutes: String(state.settings.reminderMinutes),
    eventRemindersEnabled: Boolean(state.settings.eventRemindersEnabled),
    eventReminderMinutes: String(state.settings.eventReminderMinutes),
    theme: state.settings.theme || 'system',
    relayUrl: state.aiConfig.relayUrl || '',
  };
  state.settingsFeedback = null;
  render();
}

function renderSettings() {
  const d = state.settingsDraft;
  const header = createEl('div', { className: 'subpage-bar' }, [
    createEl('button', {
      className: 'btn-text',
      textContent: '← 返回',
      onClick: () => {
        state.view = 'home';
        render();
      },
    }),
    createEl('div', { className: 'subpage-title', textContent: '设置' }),
    createEl('button', {
      className: 'btn-text',
      textContent: '保存',
      onClick: saveSettingsDraft,
    }),
  ]);

  const body = createEl('div', { className: 'scroll-body' });
  if (state.settingsFeedback) {
    body.appendChild(
      createEl('div', {
        className: state.settingsFeedback.ok ? 'success-text' : 'error-text',
        textContent: state.settingsFeedback.text,
      })
    );
  }

  // Semester
  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { className: 'section-title', textContent: '学期与教学周' }),
      createEl('div', { className: 'field' }, [
        createEl('label', { className: 'field-label', textContent: '学年起始年份（如 2026）' }),
        createEl('input', {
          className: 'input',
          type: 'number',
          value: d.academicYear,
          onInput: (e) => {
            d.academicYear = e.target.value.slice(0, 4);
          },
        }),
      ]),
      createEl('div', { className: 'row-wrap' }, [
        createEl('button', {
          className: `chip ${d.term === 1 ? 'is-selected' : ''}`,
          textContent: '第一学期',
          onClick: () => {
            d.term = 1;
            render();
          },
        }),
        createEl('button', {
          className: `chip ${d.term === 2 ? 'is-selected' : ''}`,
          textContent: '第二学期',
          onClick: () => {
            d.term = 2;
            render();
          },
        }),
      ]),
      createEl('div', { className: 'field' }, [
        createEl('label', { className: 'field-label', textContent: `第 1 周起点（自动对齐周一：${d.weekOneMonday}）` }),
        createEl('input', {
          className: 'input',
          type: 'date',
          value: d.weekOneMonday,
          onChange: (e) => {
            if (e.target.value) {
              d.weekOneMonday = previousOrSameMonday(e.target.value);
              render();
            }
          },
        }),
        createEl('div', { className: 'helper', textContent: '切换学期会隔离对应课程；个人日程按实际日期保留。' }),
      ]),
    ])
  );

  // Theme
  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { className: 'section-title', textContent: '显示主题' }),
      createEl('div', { className: 'row-wrap' }, [
        ['system', '跟随系统'],
        ['light', '纸白浅色'],
        ['dark', '墨蓝深色'],
      ].map(([val, label]) =>
        createEl('button', {
          className: `chip ${d.theme === val ? 'is-selected' : ''}`,
          textContent: label,
          onClick: () => {
            d.theme = val;
            render();
          },
        })
      )),
    ])
  );

  // Reminders
  const perm = reminderManager.notificationPermission();
  const nextRem = reminderManager.nextReminder({
    settings: state.settings,
    activeTimetable: activeTimetable(),
    events: state.events,
    receipts: state.receipts,
  });
  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { className: 'section-title', textContent: '网页提醒与日历导出' }),
      createEl('label', { className: 'switch-row' }, [
        createEl('span', { textContent: '课程提前提醒' }),
        createEl('input', {
          type: 'checkbox',
          className: 'switch',
          checked: d.remindersEnabled,
          onChange: (e) => {
            d.remindersEnabled = e.target.checked;
            render();
          },
        }),
      ]),
      createEl('div', { className: 'field' }, [
        createEl('label', { className: 'field-label', textContent: '课程提前（1—1440 分钟）' }),
        createEl('input', {
          className: 'input',
          type: 'number',
          value: d.reminderMinutes,
          onInput: (e) => {
            d.reminderMinutes = e.target.value.replace(/\D+/g, '').slice(0, 4);
          },
        }),
      ]),
      createEl('label', { className: 'switch-row' }, [
        createEl('span', { textContent: '日程提前提醒' }),
        createEl('input', {
          type: 'checkbox',
          className: 'switch',
          checked: d.eventRemindersEnabled,
          onChange: (e) => {
            d.eventRemindersEnabled = e.target.checked;
            render();
          },
        }),
      ]),
      createEl('div', { className: 'field' }, [
        createEl('label', { className: 'field-label', textContent: '日程提前（0—1440 分钟）' }),
        createEl('input', {
          className: 'input',
          type: 'number',
          value: d.eventReminderMinutes,
          onInput: (e) => {
            d.eventReminderMinutes = e.target.value.replace(/\D+/g, '').slice(0, 4);
          },
        }),
      ]),
      createEl('div', {
        className: 'helper',
        textContent: `通知权限：${perm === 'granted' ? '已开启' : perm === 'denied' ? '已拒绝（请在浏览器站点设置开启）' : perm === 'unsupported' ? '当前浏览器不支持' : '未开启'} · ${nextRem ? `下次提醒：${nextRem.title} (${nextRem.startStr.slice(5, 16)})` : '暂无待提醒事项'}`,
      }),
      createEl('div', { className: 'row-wrap' }, [
        perm !== 'granted' && perm !== 'unsupported'
          ? createEl('button', {
              className: 'btn-outline',
              textContent: '开启网页通知',
              onClick: () => reminderManager.requestPermission(),
            })
          : null,
        createEl('button', {
          className: 'btn-outline',
          textContent: '立即试响',
          onClick: () => {
            reminderManager.triggerTest(0);
            showToast('已开始试响');
          },
        }),
        createEl('button', {
          className: 'btn-outline',
          textContent: '30 秒后试响',
          onClick: () => {
            reminderManager.triggerTest(30);
            showToast('已预约 30 秒后试响（请保持页面开启）');
          },
        }),
        reminderManager.isRinging()
          ? createEl('button', {
              className: 'btn-primary',
              textContent: '停止响铃',
              onClick: () => reminderManager.stopRinging(),
            })
          : null,
      ]),
      createEl('div', { className: 'helper', textContent: '提示：手机浏览器切到后台或锁屏后会被系统冻结计时；如需离线闹钟级提醒，建议点击下方「导出 .ics 日历」导入手机系统日历。' }),
    ])
  );

  // Event presets
  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { className: 'section-title', textContent: '常用日程标题' }),
      createEl('textarea', {
        className: 'textarea',
        value: d.presetsText,
        onInput: (e) => {
          d.presetsText = e.target.value;
        },
      }),
      createEl('div', { className: 'helper', textContent: '每行一个标题，最多 12 项、每项 20 字，不可重复。' }),
    ])
  );

  // Sync relay & Backup / ICS export
  body.appendChild(
    createEl('div', { className: 'card' }, [
      createEl('div', { className: 'section-title', textContent: '同步服务与数据备份' }),
      createEl('div', { className: 'field' }, [
        createEl('label', { className: 'field-label', textContent: '同步服务地址（可选，同源访问时留空）' }),
        createEl('input', {
          className: 'input',
          placeholder: '例如 http://192.168.1.10:8787',
          value: d.relayUrl,
          onInput: (e) => {
            d.relayUrl = e.target.value;
          },
        }),
      ]),
      createEl('div', { className: 'row-wrap' }, [
        createEl('button', {
          className: 'btn-tonal',
          textContent: '导出 .ics 日历',
          onClick: () => {
            const ics = exportCalendarIcs({
              timetable: activeTimetable(),
              events: state.events,
              deadlines: state.deadlines,
              settings: state.settings,
            });
            downloadFile('qingke-bit.ics', ics, 'text/calendar;charset=utf-8');
            showToast('已导出 .ics 日历文件');
          },
        }),
        createEl('button', {
          className: 'btn-outline',
          textContent: '导出 JSON 备份',
          onClick: () => {
            const json = AppStorage.exportBackup(state);
            downloadFile(`qingke-bit-backup-${nowShanghai().date}.json`, json, 'application/json;charset=utf-8');
            showToast('已导出备份');
          },
        }),
        createEl('label', { className: 'btn-outline', style: { cursor: 'pointer' } }, [
          '导入 JSON 备份',
          createEl('input', {
            type: 'file',
            accept: '.json,application/json',
            style: { display: 'none' },
            onChange: async (e) => {
              const file = e.target.files?.[0];
              if (!file) return;
              try {
                const parsed = AppStorage.parseBackup(await file.text());
                state.settings = parsed.settings;
                state.timetablesBySemester = parsed.timetablesBySemester;
                state.events = parsed.events;
                state.deadlines = parsed.deadlines;
                state.inbox = parsed.inbox;
                await Promise.all([
                  AppStorage.saveSettings(state.settings),
                  AppStorage.saveTimetables(state.timetablesBySemester),
                  AppStorage.saveEvents(state.events),
                  AppStorage.saveDeadlines(state.deadlines),
                  AppStorage.saveInbox(state.inbox),
                ]);
                applyTheme();
                openSettingsPage();
                showToast('备份已恢复');
              } catch (err) {
                state.settingsFeedback = { ok: false, text: err.message || '备份导入失败' };
                render();
              }
            },
          }),
        ]),
      ]),
    ])
  );

  return createEl('div', { className: 'subpage' }, [header, body]);
}

async function saveSettingsDraft() {
  const d = state.settingsDraft;
  const candidate = {
    ...state.settings,
    academicYear: Number.parseInt(d.academicYear, 10),
    term: d.term,
    weekOneMonday: d.weekOneMonday,
    eventPresets: d.presetsText.split(/\r?\n/).map((x) => x.trim()).filter(Boolean),
    remindersEnabled: d.remindersEnabled,
    reminderMinutes: Number.parseInt(d.reminderMinutes, 10),
    eventRemindersEnabled: d.eventRemindersEnabled,
    eventReminderMinutes: Number.parseInt(d.eventReminderMinutes, 10),
    theme: d.theme,
    revision: (state.settings.revision || 0) + 1,
  };
  const issue = validateSettings(candidate);
  if (issue) {
    state.settingsFeedback = { ok: false, text: SETTINGS_ISSUE_TEXT[issue] || '设置内容无效' };
    render();
    return;
  }
  state.settings = candidate;
  state.aiConfig = { ...state.aiConfig, relayUrl: d.relayUrl.trim() };
  await Promise.all([
    AppStorage.saveSettings(state.settings),
    AppStorage.saveAiConfig(state.aiConfig),
  ]);
  applyTheme();
  state.week = currentWeekNumber();
  state.settingsFeedback = { ok: true, text: '设置已保存' };
  render();
}

function downloadFile(filename, content, mime) {
  const blob = new Blob([content], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

// ============================================================================
// MODALS (COURSE DETAIL, EVENT EDITOR, DEADLINE EDITOR, AI SETTINGS)
// ============================================================================

function openEventEditor({ mode, event, draftId = null, startConfirmed = true }) {
  const base = eventSeriesBase(event);
  state.modal = {
    type: 'EVENT_EDITOR',
    mode,
    draftId,
    startConfirmed,
    openedOccurrence: event.seriesStart ? event.start : null,
    event: {
      ...base,
      repeat: base.repeat ? { ...base.repeat } : { frequency: 'NONE', count: 1 },
    },
    conflicts: [],
    error: '',
    customDuration: ![15, 30, 45, 60].includes(base.durationMinutes),
  };
  render();
}

function openDeadlineEditor({ mode, task, draftId = null }) {
  state.modal = {
    type: 'DEADLINE_EDITOR',
    mode,
    draftId,
    task: {
      ...task,
      due: { date: task.due?.date || nowShanghai().date, time: task.due?.time || null },
    },
    error: '',
  };
  render();
}

function renderModal() {
  const m = state.modal;
  if (!m) return null;

  const backdrop = createEl('div', {
    className: 'modal-backdrop',
    onClick: (e) => {
      if (e.target === backdrop) {
        state.modal = null;
        render();
      }
    },
  });

  if (m.type === 'COURSE_DETAIL') {
    const occ = m.occurrence;
    const dateStr = occ.start.slice(0, 10);
    const sheet = createEl('div', { className: 'modal-sheet' }, [
      createEl('div', { className: 'modal-header', textContent: occ.course.name }),
      createEl('div', { className: 'modal-body' }, [
        createEl('div', { textContent: `${DisplayTime.date(dateStr, true)} ${WEEKDAYS_SHORT[occ.rule.weekday - 1]}` }),
        createEl('div', { textContent: BitAcademicCalendar.courseTimeRange(occ.rule) }),
        createEl('div', { textContent: occ.rule.location }),
        createEl('div', { textContent: WeekPatternParser.format(occ.rule.weeks) }),
        occ.rule.teacher ? createEl('div', { textContent: `教师：${occ.rule.teacher}` }) : null,
        createEl('div', { className: 'helper', textContent: `课程编号：${occ.course.code || '—'} · 教学班：${occ.course.classNumber || '—'}` }),
      ]),
      createEl('div', { className: 'modal-footer' }, [
        createEl('button', {
          className: 'btn-primary',
          textContent: '关闭',
          onClick: () => {
            state.modal = null;
            render();
          },
        }),
      ]),
    ]);
    backdrop.appendChild(sheet);
    return backdrop;
  }

  if (m.type === 'REVIEW_NOTES') {
    const saved = m.saved;
    const unarranged = saved.courses.filter((c) => !saved.meetings.some((r) => r.courseId === c.id));
    const sheet = createEl('div', { className: 'modal-sheet' }, [
      createEl('div', { className: 'modal-header', textContent: '待核对课程' }),
      createEl('div', { className: 'modal-body' }, [
        ...unarranged.map((c) => createEl('div', { style: { fontWeight: 600 }, textContent: `${c.name}（无排课时间）` })),
        ...(saved.reviewNotes || []).map((n) => createEl('div', { className: 'raw-pre', textContent: n })),
      ]),
      createEl('div', { className: 'modal-footer' }, [
        createEl('button', {
          className: 'btn-primary',
          textContent: '关闭',
          onClick: () => {
            state.modal = null;
            render();
          },
        }),
      ]),
    ]);
    backdrop.appendChild(sheet);
    return backdrop;
  }

  if (m.type === 'EVENT_EDITOR') {
    const ev = m.event;
    const [datePart, timePart] = ev.start.split('T');
    const endStr = addMinutes(ev.start, ev.durationMinutes);
    const hours = Math.floor(ev.durationMinutes / 60);
    const mins = ev.durationMinutes % 60;
    const isSeriesEdit = (ev.revision > 0 && (m.openedOccurrence || ev.repeat.frequency !== 'NONE'));

    const sheet = createEl('div', { className: 'modal-sheet' }, [
      createEl('div', {
        className: 'modal-header',
        textContent: m.mode === 'FROM_DRAFT' ? '核对并加入日程' : isSeriesEdit ? '编辑重复日程' : ev.revision > 0 ? '编辑日程' : '新建日程',
      }),
      createEl('div', { className: 'modal-body' }, [
        isSeriesEdit ? createEl('div', { className: 'helper', textContent: '这次修改会应用到整个系列。' }) : null,
        createEl('div', { className: 'row-wrap' }, [
          createEl('div', { className: 'field', style: { flex: 1 } }, [
            createEl('label', { className: 'field-label', textContent: ev.repeat.frequency !== 'NONE' ? '首次开始日期' : '开始日期' }),
            createEl('input', {
              type: 'date',
              className: 'input',
              value: datePart,
              onChange: (e) => {
                if (e.target.value) {
                  ev.start = `${e.target.value}T${timePart}`;
                  m.startConfirmed = true;
                  m.conflicts = [];
                  m.error = '';
                  render();
                }
              },
            }),
          ]),
          createEl('div', { className: 'field', style: { width: '125px' } }, [
            createEl('label', { className: 'field-label', textContent: '开始时刻' }),
            createEl('input', {
              type: 'time',
              className: 'input',
              value: timePart,
              onChange: (e) => {
                if (e.target.value) {
                  ev.start = `${datePart}T${e.target.value.slice(0, 5)}`;
                  m.startConfirmed = true;
                  m.conflicts = [];
                  m.error = '';
                  render();
                }
              },
            }),
          ]),
        ]),
        createEl('div', { className: 'helper', textContent: m.startConfirmed ? `结束：${DisplayTime.end(ev.start, endStr)}` : '请先确认开始日期与时刻' }),
        ev.revision === 0 && state.settings.eventPresets?.length > 0
          ? createEl('div', { className: 'row-wrap' }, state.settings.eventPresets.map((p) =>
              createEl('button', {
                className: 'chip',
                textContent: p,
                onClick: () => {
                  ev.title = p;
                  m.error = '';
                  render();
                },
              })
            ))
          : null,
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '日程标题' }),
          createEl('input', {
            className: 'input',
            placeholder: '请输入标题',
            maxLength: EventRules.MAX_TITLE,
            value: ev.title,
            onInput: (e) => {
              ev.title = e.target.value;
              m.conflicts = [];
              m.error = '';
            },
          }),
        ]),
        createEl('div', { className: 'field' }, [
          createEl('span', { className: 'field-label', textContent: '时长' }),
          createEl('div', { className: 'row-wrap' }, [
            ...[15, 30, 45, 60].map((min) =>
              createEl('button', {
                className: `chip ${!m.customDuration && ev.durationMinutes === min ? 'is-selected' : ''}`,
                textContent: `${min} 分`,
                onClick: () => {
                  ev.durationMinutes = min;
                  m.customDuration = false;
                  m.conflicts = [];
                  render();
                },
              })
            ),
            createEl('button', {
              className: `chip ${m.customDuration ? 'is-selected' : ''}`,
              textContent: m.customDuration ? `自定 · ${ev.durationMinutes} 分` : '自定',
              onClick: () => {
                m.customDuration = !m.customDuration;
                render();
              },
            }),
          ]),
          m.customDuration
            ? createEl('div', { className: 'row-wrap', style: { marginTop: '6px' } }, [
                createEl(
                  'select',
                  {
                    className: 'select',
                    style: { flex: 1 },
                    onChange: (e) => {
                      ev.durationMinutes = Number(e.target.value) * 60 + mins;
                      m.conflicts = [];
                      render();
                    },
                  },
                  Array.from({ length: 24 }, (_, h) =>
                    createEl('option', { value: String(h), selected: h === hours, textContent: `${h} 小时` })
                  )
                ),
                createEl(
                  'select',
                  {
                    className: 'select',
                    style: { flex: 1 },
                    onChange: (e) => {
                      ev.durationMinutes = hours * 60 + Number(e.target.value);
                      m.conflicts = [];
                      render();
                    },
                  },
                  Array.from({ length: 60 }, (_, min) =>
                    createEl('option', { value: String(min), selected: min === mins, textContent: `${min} 分钟` })
                  )
                ),
              ])
            : null,
        ]),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '地点（可选）' }),
          createEl('input', {
            className: 'input',
            placeholder: '例如 图书馆 / 线上腾讯会议',
            maxLength: EventRules.MAX_LOCATION,
            value: ev.location,
            onInput: (e) => {
              ev.location = e.target.value;
            },
          }),
        ]),
        createEl('div', { className: 'row-wrap' }, [
          createEl('div', { className: 'field', style: { flex: 1 } }, [
            createEl('label', { className: 'field-label', textContent: '重复规则' }),
            createEl(
              'select',
              {
                className: 'select',
                onChange: (e) => {
                  const freq = e.target.value;
                  ev.repeat = { frequency: freq, count: freq === 'NONE' ? 1 : Math.max(2, ev.repeat.count || 4) };
                  m.conflicts = [];
                  render();
                },
              },
              RepeatFrequencies.map((f) =>
                createEl('option', { value: f.id, selected: f.id === ev.repeat.frequency, textContent: f.label })
              )
            ),
          ]),
          ev.repeat.frequency !== 'NONE'
            ? createEl('div', { className: 'field', style: { width: '115px' } }, [
                createEl('label', { className: 'field-label', textContent: `总次数 (2-${MAX_REPEAT_COUNT})` }),
                createEl('input', {
                  type: 'number',
                  className: 'input',
                  value: String(ev.repeat.count),
                  min: 2,
                  max: MAX_REPEAT_COUNT,
                  onInput: (e) => {
                    const v = e.target.value.trim();
                    ev.repeat.count = v === '' ? 0 : Number.parseInt(v, 10) || 0;
                    m.conflicts = [];
                  },
                }),
              ])
            : null,
        ]),
        m.conflicts.length > 0
          ? createEl('div', { className: 'card-soft' }, [
              createEl('div', { className: 'error-text', textContent: '此日程与以下安排重叠（可调整时间，或点击「仍然保存」）：' }),
              ...m.conflicts.slice(0, 6).map((c) =>
                createEl('div', { className: 'helper', textContent: `${c.title} · ${DisplayTime.range(c.start, c.end)}` })
              ),
            ])
          : null,
        m.error ? createEl('div', { className: 'error-text', textContent: m.error }) : null,
      ]),
      createEl('div', { className: 'modal-footer' }, [
        ev.revision > 0
          ? createEl('button', {
              className: 'btn-text btn-danger',
              style: { marginRight: 'auto' },
              textContent: isSeriesEdit ? '删除系列' : '删除',
              onClick: async () => {
                if (!confirm(`确认删除「${ev.title}」？`)) return;
                state.events = state.events.filter((x) => x.id !== ev.id);
                await AppStorage.saveEvents(state.events);
                state.modal = null;
                showToast('日程已删除');
                render();
              },
            })
          : null,
        createEl('button', {
          className: 'btn-text',
          textContent: '取消',
          onClick: () => {
            state.modal = null;
            render();
          },
        }),
        createEl('button', {
          className: 'btn-primary',
          textContent: m.conflicts.length > 0 ? '仍然保存' : '保存',
          onClick: () => saveEventFromModal(m.conflicts.length > 0),
        }),
      ]),
    ]);
    backdrop.appendChild(sheet);
    return backdrop;
  }

  if (m.type === 'DEADLINE_EDITOR') {
    const t = m.task;
    const sheet = createEl('div', { className: 'modal-sheet' }, [
      createEl('div', { className: 'modal-header', textContent: t.revision > 0 ? '修改截止待办' : '新建截止待办' }),
      createEl('div', { className: 'modal-body' }, [
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '待办标题' }),
          createEl('input', {
            className: 'input',
            maxLength: EventRules.MAX_TITLE,
            value: t.title,
            onInput: (e) => {
              t.title = e.target.value;
              m.error = '';
            },
          }),
        ]),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '截止日期' }),
          createEl('input', {
            type: 'date',
            className: 'input',
            value: t.due.date,
            onChange: (e) => {
              if (e.target.value) t.due.date = e.target.value;
            },
          }),
        ]),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '截止时刻（可选）' }),
          createEl('div', { className: 'row-between' }, [
            createEl('input', {
              type: 'time',
              className: 'input',
              value: t.due.time || '',
              onChange: (e) => {
                t.due.time = e.target.value ? e.target.value.slice(0, 5) : null;
              },
            }),
            createEl('button', {
              className: 'btn-text',
              textContent: '不限时刻',
              onClick: () => {
                t.due.time = null;
                render();
              },
            }),
          ]),
        ]),
        m.error ? createEl('div', { className: 'error-text', textContent: m.error }) : null,
      ]),
      createEl('div', { className: 'modal-footer' }, [
        t.revision > 0
          ? createEl('button', {
              className: 'btn-text btn-danger',
              style: { marginRight: 'auto' },
              textContent: '删除',
              onClick: async () => {
                if (!confirm(`删除待办「${t.title}」？`)) return;
                state.deadlines = state.deadlines.filter((x) => x.id !== t.id);
                await AppStorage.saveDeadlines(state.deadlines);
                state.modal = null;
                showToast('待办已删除');
                render();
              },
            })
          : null,
        createEl('button', {
          className: 'btn-text',
          textContent: '取消',
          onClick: () => {
            state.modal = null;
            render();
          },
        }),
        createEl('button', {
          className: 'btn-primary',
          textContent: m.mode === 'FROM_DRAFT' ? '加入待办' : '保存待办',
          onClick: async () => {
            const candidate = { ...t, title: t.title.trim(), revision: (t.revision || 0) + 1 };
            if (!DeadlineRules.isValid(candidate)) {
              m.error = '请检查待办标题和截止日期';
              render();
              return;
            }
            const exists = state.deadlines.some((x) => x.id === candidate.id);
            state.deadlines = exists
              ? state.deadlines.map((x) => (x.id === candidate.id ? candidate : x))
              : [...state.deadlines, candidate];
            await AppStorage.saveDeadlines(state.deadlines);
            if (m.draftId) {
              state.inbox.drafts = state.inbox.drafts.map((d) =>
                d.id === m.draftId ? { ...d, savedEventId: candidate.id, revision: (d.revision || 0) + 1 } : d
              );
              await AppStorage.saveInbox(state.inbox);
            }
            state.modal = null;
            showToast('待办已保存');
            render();
          },
        }),
      ]),
    ]);
    backdrop.appendChild(sheet);
    return backdrop;
  }

  if (m.type === 'AI_SETTINGS') {
    const hasKey = Boolean(state.aiConfig.apiKey);
    const sheet = createEl('div', { className: 'modal-sheet' }, [
      createEl('div', { className: 'modal-header', textContent: 'AI 设置（DeepSeek · deepseek-flash）' }),
      createEl('div', { className: 'modal-body' }, [
        createEl('div', {
          className: 'helper',
          textContent: hasKey ? 'API 密钥已保存在本机浏览器。留空保留，输入新值可替换。' : '请填写你自己的 DeepSeek API 密钥，仅保存在本机浏览器。',
        }),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: 'DeepSeek API 密钥' }),
          createEl('input', {
            type: 'password',
            className: 'input',
            placeholder: hasKey ? '已保存（留空不变）' : 'sk-...',
            value: m.apiKey,
            onInput: (e) => {
              m.apiKey = e.target.value;
            },
          }),
        ]),
        createEl('div', { className: 'field' }, [
          createEl('label', { className: 'field-label', textContent: '未注明时长时的预设（1–1439 分钟）' }),
          createEl('input', {
            type: 'number',
            className: 'input',
            value: m.defaultDuration,
            onInput: (e) => {
              m.defaultDuration = e.target.value.replace(/\D+/g, '').slice(0, 4);
            },
          }),
        ]),
        hasKey
          ? createEl('button', {
              className: 'btn-text btn-danger',
              textContent: '删除已保存密钥',
              onClick: async () => {
                state.aiConfig = { ...state.aiConfig, apiKey: '' };
                await AppStorage.saveAiConfig(state.aiConfig);
                m.apiKey = '';
                render();
              },
            })
          : null,
        m.error ? createEl('div', { className: 'error-text', textContent: m.error }) : null,
      ]),
      createEl('div', { className: 'modal-footer' }, [
        createEl('button', {
          className: 'btn-text',
          textContent: '取消',
          onClick: () => {
            state.modal = null;
            render();
          },
        }),
        createEl('button', {
          className: 'btn-primary',
          textContent: '保存',
          onClick: async () => {
            const dur = Number.parseInt(m.defaultDuration, 10);
            if (!Number.isInteger(dur) || dur < 1 || dur > 1439) {
              m.error = '预设时长须为 1—1439 分钟';
              render();
              return;
            }
            const nextKey = m.apiKey.trim() || state.aiConfig.apiKey;
            state.aiConfig = { ...state.aiConfig, apiKey: nextKey, defaultDuration: dur };
            await AppStorage.saveAiConfig(state.aiConfig);
            state.modal = null;
            showToast('AI 设置已保存');
            render();
          },
        }),
      ]),
    ]);
    backdrop.appendChild(sheet);
    return backdrop;
  }

  return null;
}

async function saveEventFromModal(confirmConflicts) {
  const m = state.modal;
  if (!m.startConfirmed) {
    m.error = '请先确认开始日期与时刻';
    render();
    return;
  }
  const candidate = {
    ...m.event,
    title: m.event.title.trim(),
    location: (m.event.location || '').trim(),
    revision: m.event.revision || 0,
  };
  const issue = EventRules.validationIssue(candidate);
  if (issue) {
    m.error =
      issue === 'TITLE'
        ? '请输入日程标题'
        : issue === 'DURATION'
          ? '请选择 1 分钟至 23 小时 59 分钟的时长'
          : issue === 'REPEAT'
            ? '重复次数须为 2—365 次；“每个工作日”不能从周六或周日开始'
            : '日程时间或格式无效';
    render();
    return;
  }

  const conflicts = EventRules.conflicts(candidate, state.events, activeTimetable());
  if (conflicts.length > 0 && !confirmConflicts) {
    m.conflicts = conflicts;
    render();
    return;
  }

  const savedItem = { ...candidate, revision: candidate.revision + 1 };
  const exists = state.events.some((x) => x.id === savedItem.id);
  state.events = exists
    ? state.events.map((x) => (x.id === savedItem.id ? savedItem : x))
    : [...state.events, savedItem];
  await AppStorage.saveEvents(state.events);

  if (m.draftId) {
    state.inbox.drafts = state.inbox.drafts.map((d) =>
      d.id === m.draftId ? { ...d, savedEventId: savedItem.id, revision: (d.revision || 0) + 1 } : d
    );
    await AppStorage.saveInbox(state.inbox);
  }

  const targetWeek = BitAcademicCalendar.weekOf(savedItem.start.slice(0, 10), activeSemester());
  if (targetWeek >= 1 && targetWeek <= BitAcademicCalendar.MAX_SUPPORTED_WEEK) {
    state.week = targetWeek;
  }
  state.modal = null;
  showToast('日程已保存');
  render();
}

// ============================================================================
// APP LIFECYCLE & RENDER
// ============================================================================

function render() {
  if (!state.loaded) return;
  appRoot.innerHTML = '';

  if (state.view === 'agenda') appRoot.appendChild(renderAgenda());
  else if (state.view === 'inbox') appRoot.appendChild(renderInbox());
  else if (state.view === 'sync') appRoot.appendChild(renderSync());
  else if (state.view === 'settings') appRoot.appendChild(renderSettings());
  else appRoot.appendChild(renderHome());

  const modalEl = renderModal();
  if (modalEl) appRoot.appendChild(modalEl);
}

async function init() {
  const data = await AppStorage.loadAll();
  Object.assign(state, data);
  state.loaded = true;
  state.week = currentWeekNumber();
  applyTheme();
  render();
  reminderManager.start();

  // Keep today / active slot highlight fresh every minute
  setInterval(() => {
    if (state.view === 'home' && !state.modal) render();
  }, 60_000);

  if (globalThis.matchMedia) {
    globalThis.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', () => {
      if (state.settings.theme === 'system') applyTheme();
    });
  }

  if ('serviceWorker' in navigator && globalThis.isSecureContext) {
    navigator.serviceWorker.register('/sw.js').catch(() => {});
  }
}

init();
