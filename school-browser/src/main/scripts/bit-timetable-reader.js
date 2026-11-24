(function (limits) {
    "use strict";

    const labels = new Map(Object.entries(limits.weekdayLabels));
    const requiredDays = new Set(labels.values()).size;
    const reply = (status, rows) => JSON.stringify({ status, rows });
    const visible = (element) => {
        const style = window.getComputedStyle(element);
        return style.display !== "none" && style.visibility !== "hidden" &&
            element.getClientRects().length > 0;
    };
    const hasHeader = (row) => {
        const days = new Set();
        for (const cell of row) {
            const day = cell.split(/\r?\n/).map(text => labels.get(text.trim())).find(Boolean);
            if (day) days.add(day);
        }
        return days.size === requiredDays;
    };

    // Inspect only visible semantic tables/grids, never the whole page or form values.
    const roots = Array.from(document.querySelectorAll('table,[role="table"],[role="grid"]'));
    const candidates = [];
    let oversized = false;
    for (const root of roots) {
        if (!visible(root) || root.querySelector('form,input,textarea,select')) continue;
        const nativeTable = root.tagName === "TABLE";
        const elements = nativeTable ? Array.from(root.rows) :
            Array.from(root.querySelectorAll('[role="row"]'));
        const ownRows = elements.filter(element => visible(element) && (nativeTable ?
            element.closest("table") === root : element.closest('[role="table"],[role="grid"]') === root));
        const cellsOf = element => nativeTable ? Array.from(element.cells) :
            Array.from(element.querySelectorAll('[role="cell"],[role="gridcell"],[role="columnheader"],[role="rowheader"]'));
        // Only header candidates are inspected before accepting a timetable container.
        const headers = ownRows.slice(0, 4).map(element => cellsOf(element).map(cell => visible(cell) ? cell.innerText.trim() : ""));
        if (!headers.some(hasHeader)) continue;
        const rows = [];
        let total = 0;
        let tooLarge = false;
        for (const element of ownRows) {
            const cells = cellsOf(element);
            if (cells.length > limits.maxColumns || rows.length >= limits.maxRows) {
                tooLarge = true;
                break;
            }
            const texts = [];
            for (const cell of cells) {
                const text = visible(cell) ? cell.innerText.trim() : "";
                if (text.length > limits.maxCellChars) { tooLarge = true; break; }
                total += text.length;
                if (total > limits.maxTextChars) { tooLarge = true; break; }
                texts.push(text);
            }
            if (tooLarge) break;
            rows.push(texts);
        }
        if (tooLarge) { oversized = true; continue; }
        candidates.push({ root, rows });
    }
    // A nested grid belongs to its smallest matching container.
    const tables = candidates.filter(candidate => !candidates.some(other =>
        other !== candidate && candidate.root.contains(other.root)));
    if (tables.length > 1) return reply("multiple");
    if (tables.length === 0) return reply(oversized ? "too_large" : "unsupported");
    return reply("ok", tables[0].rows);
})
