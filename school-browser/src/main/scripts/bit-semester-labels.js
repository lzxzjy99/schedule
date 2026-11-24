(function () {
    "use strict";
    // Selected option text and visible semantic headings only; never form values or page body.
    const nodes = Array.from(document.querySelectorAll(
        'select option:checked,[role="combobox"],[role="heading"],h1,h2,h3,caption'
    )).slice(0, 80);
    const visible = element => {
        const subject = element.tagName === "OPTION" ? element.closest("select") : element;
        if (!subject) return false;
        const style = getComputedStyle(subject);
        return style.display !== "none" && style.visibility !== "hidden" && subject.getClientRects().length > 0;
    };
    const labels = nodes.filter(visible).slice(0, 40)
        .map(element => (element.textContent || "").trim()).filter(text => text.length <= 160);
    return JSON.stringify({ labels });
})()
