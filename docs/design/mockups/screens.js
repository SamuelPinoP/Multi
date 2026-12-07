// Screens for the design mockups of Multi's redesign (#755). Open index.html?look=a (or b, c).
const LOOK = new URLSearchParams(location.search).get("look") || "a";
const I = window.ICONS;

// One name per meaning: [Lucide for looks A and B, Material for look C].
const ICON = {
  menu: ["menu", "menu"], search: ["search", "search"], home: ["house", "home"], tasks: ["square-check-big", "task_alt"],
  calendar: ["calendar-days", "calendar_month"], notes: ["notebook-pen", "sticky_note_2"], goals: ["target", "track_changes"],
  plus: ["plus", "add"], filter: ["list-filter", "filter_list"], more: ["ellipsis", "more_vert"],
  chevDown: ["chevron-down", "expand_more"], chevRight: ["chevron-right", "chevron_right"], chevLeft: ["chevron-left", "chevron_left"],
  send: ["arrow-up", "arrow_upward"], flag: ["flag", "flag"], pin: ["map-pin", "place"], bell: ["bell", "notifications"],
  repeat: ["repeat", "repeat"], check: ["check", "check"], minimize: ["chevron-down", "keyboard_arrow_down"],
  today: ["calendar", "today"], backspace: ["delete", "backspace"], shift: ["arrow-big-up", "keyboard_capslock"],
  enter: ["corner-down-left", "keyboard_return"], mic: ["mic", "mic"], keyboard: ["keyboard", "keyboard_arrow_down"],
};

function icon(name, size = 20, { filled = false, stroke = 2, look = LOOK } = {}) {
  const [lucide, material] = ICON[name] || [name, name];
  if (look === "c") {
    const paths = (!filled && I.materialOutlined[material]) || I.material[material];
    if (!paths) throw new Error("missing material icon " + material);
    return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">${paths
      .map((p) => `<path d="${p.d}"${p.o < 1 ? ` opacity="${p.o}"` : ""}/>`)
      .join("")}</svg>`;
  }
  const nodes = I.lucide[lucide];
  if (!nodes) throw new Error("missing lucide icon " + lucide);
  const inner = nodes.map(([tag, a]) => `<${tag} ${Object.entries(a).map(([k, v]) => `${k}="${v}"`).join(" ")}/>`).join("");
  return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${stroke}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${inner}</svg>`;
}

// The AI's mark, from AI Multi's ai-spark.tsx: the big star in the accent, the small one in --ai-spark.
const spark = (size = 18) =>
  `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true"><path fill="var(--accent)" d="M10.5 4.5C11.2 10.1 12.9 11.8 18.5 12.5C12.9 13.2 11.2 14.9 10.5 20.5C9.8 14.9 8.1 13.2 2.5 12.5C8.1 11.8 9.8 10.1 10.5 4.5Z"/><path fill="var(--ai-spark)" d="M19 2.5C19.3 4.4 19.6 4.7 21.5 5C19.6 5.3 19.3 5.6 19 7.5C18.7 5.6 18.4 5.3 16.5 5C18.4 4.7 18.7 4.4 19 2.5Z"/></svg>`;

const C = LOOK === "c";
const B = LOOK === "b";

// ---------- System chrome ----------
const statusBar = () => `<div class="statusbar"><span>10:15</span><span class="cam"></span><span class="sys">
  <svg width="16" height="16" viewBox="0 0 24 24"><path fill="currentColor" d="M12 20.5 1.2 7.9C4.1 5.4 7.9 4 12 4s7.9 1.4 10.8 3.9z"/></svg>
  <svg width="15" height="15" viewBox="0 0 24 24"><path fill="currentColor" d="M3 21h18V3z"/></svg>
  <svg width="9" height="16" viewBox="0 0 10 17"><rect x=".5" y="1.6" width="9" height="15.2" rx="2.2" fill="currentColor"/><rect x="3" y="0" width="4" height="2.4" rx=".7" fill="currentColor"/></svg>
</span></div>`;

// ---------- Top bars ----------
const topBar = () => `<header class="topbar">
  <span class="iconbtn">${icon("menu", 21)}</span>
  <span class="brand"><span class="mark">M</span>Multi</span>
  <span class="spacer"></span>
  <span class="iconbtn">${icon("search", 20)}</span>
</header>`;

const appBar = (title, { trailing = ["search"], dropdown = false } = {}) => `<header class="topbar">
  <span class="iconbtn lead">${icon("menu", 24)}</span>
  <span class="apptitle">${title}${dropdown ? icon("chevDown", 24) : ""}</span>
  ${trailing.map((t) => `<span class="iconbtn">${icon(t, 24)}</span>`).join("")}
</header>`;

// ---------- Tabs, the + and the AI bar ----------
const TABS = [["home", "Home"], ["tasks", "Tasks"], null, ["calendar", "Calendar"], ["notes", "Notes"]];

function tabBar(active) {
  return `<nav class="tabbar">${TABS.map((t) => {
    if (!t) return `<span class="plusbtn">${icon("plus", C ? 24 : 22, { stroke: 2.25 })}</span>`;
    const [key, label] = t;
    const on = key === active;
    const glyph = C ? icon(key, 24, { filled: on }) : icon(key, 21, { stroke: on ? 2.2 : 1.9 });
    return `<span class="tab${on ? " on" : ""}" data-sec="${key}">${LOOK === "a" ? glyph : `<span class="ind">${glyph}</span>`}<span>${label}</span></span>`;
  }).join("")}</nav>`;
}

const aiBar = (text = "") => `<div class="aibar">${spark(C ? 22 : 19)}
  <span class="ph-text"${text ? ' style="color:var(--ink)"' : ""}>${text || "Add a task…"}</span>
  <span class="send${text ? " ready" : ""}">${icon("send", 20, { stroke: 2.25 })}</span></div>`;

// ---------- Shared pieces ----------
const tile = (sec, name, size = 16) => (B ? `<span class="tile" data-sec="${sec}">${icon(name, size)}</span>` : "");

function taskRow(title, sub, prio = "", danger = false) {
  const label = { high: "High", med: "Med", low: "Low" }[prio];
  return `<div class="trow"><span class="check${danger ? " danger" : ""}"></span>
    <div class="body"><div class="t">${title}</div><div class="s">${sub}</div></div>
    ${label ? `<span class="prio ${prio}">${label}</span>` : ""}</div>`;
}

const bars = (heights, onIndex) =>
  `<div class="bars">${heights.map((h, i) => `<i class="${i === onIndex ? "on" : ""}" style="height:${h}px"></i>`).join("")}</div>`;

const pips = (done, total) => `<span class="pips">${Array.from({ length: total }, (_, i) => `<i class="${i < done ? "on" : ""}"></i>`).join("")}</span>`;

// ---------- Home ----------
function homePage() {
  return `${B ? '<div class="tint aurora"></div>' : ""}
  ${C ? appBar("Multi") : topBar()}
  <main class="page stack">
    <div>
      <div class="date">Monday, December 7</div>
      <div class="greeting">Good morning</div>
      <div class="summary">3 tasks due today and <b>1 overdue</b>.</div>
    </div>
    <section class="card nownext" data-sec="events">
      <div><div class="kicker"><span class="dot"></span>Next · in 15 min</div>
        <div class="ev-title">Team standup</div><div class="ev-sub">10:30 AM · Room 4B</div>
        <div class="meter"><i style="width:75%"></i></div></div>
      <div><div class="kicker">Later today</div>
        <div class="ev-title">Dentist</div><div class="ev-sub">4:30 PM · 2 Elm St</div></div>
    </section>
    <section class="card stats" data-sec="tasks">
      <div><div class="stat-label">Due today</div><div class="stat-num">3</div>${bars([3, 3, 3, 3, 3, 3, 16], 6)}</div>
      <div><div class="stat-label">Overdue</div><div class="stat-num" style="color:var(--danger)">1</div>${bars([3, 3, 3, 3, 3, 3, 9], 6)}</div>
      <div><div class="stat-label">Done this week</div><div class="stat-num">6</div>${bars([5, 9, 3, 12, 7, 16, 3], 5)}</div>
    </section>
    <section class="card quickadd" data-sec="tasks"><span class="plus">${icon("plus", 20)}</span><span>Add a task</span>
      <span class="tools">${icon("today", 19)}${icon("flag", 19)}</span></section>
    <section class="card" data-sec="tasks">
      <div class="card-head">${tile("tasks", "tasks")}<h3>Focus</h3><a>View all</a></div>
      ${taskRow("Pay the electricity bill", '<span class="overdue">Yesterday</span>', "high", true)}
      ${taskRow("Call the bank about the card", '<span class="today">Today</span>', "med")}
      ${taskRow("Return the library books", '<span class="today">Today</span>')}
    </section>
    <section class="card goalcard" data-sec="goals">
      <div class="card-head">${tile("goals", "goals")}<h3>This week</h3><a>Weekly Goals</a></div>
      <div class="goal"><span class="name">Run</span>${pips(2, 3)}<span class="count">2 of 3</span></div>
      <div class="goal"><span class="name">Read 20 pages</span>${pips(4, 7)}<span class="count">4 of 7</span></div>
    </section>
  </main>`;
}

// ---------- Tasks ----------
function tasksPage() {
  const head = C
    ? `${appBar("", { trailing: ["search", "filter"] })}<div class="medium-title">Tasks</div>`
    : `${topBar()}<div class="ph" data-sec="tasks">${tile("tasks", "tasks", 20)}<h1>Tasks</h1><span class="iconbtn">${icon("filter", 21)}</span></div>`;
  const seg = (label, on) => `<span class="${on ? "on" : ""}">${C && on ? icon("check", 18) : ""}${label}</span>`;
  const group = (label, n, cls = "", folded = false) =>
    `<div class="group ${cls}">${folded ? `<span class="chev">${icon("chevRight", 16)}</span>` : ""}${label} <span class="n">${n}</span></div>`;
  return `${B ? '<div class="tint" data-sec="tasks"></div>' : ""}${head}
  <div class="segmented">${seg("All", true)}${seg("Active")}${seg("Done")}</div>
  <div class="list"${C ? "" : ' style="margin-top:14px;background:var(--surface);border-top:1px solid var(--line);position:relative;z-index:1;padding-bottom:200px"'}>
    ${group("Overdue", 1, "danger")}
    ${taskRow("Pay the electricity bill", '<span class="overdue">Yesterday</span>', "high", true)}
    ${group("Today", 3)}
    ${taskRow("Call the bank about the card", '<span class="today">Today</span>', "med")}
    ${taskRow("Return the library books", '<span class="today">Today</span>')}
    ${taskRow("Buy groceries for the week", '<span class="today">Today</span>', "low")}
    ${group("Upcoming", 2)}
    ${taskRow("Renew the car insurance", "Fri, Dec 11", "med")}
    ${taskRow("Plan Lisa’s birthday dinner", "Sat, Dec 19")}
    ${group("Done", 4, "", true)}
  </div>`;
}

// ---------- Calendar ----------
const WEEK = [
  { d: 6, cls: "past", dots: ["g f"] },
  { d: 7, cls: "sel", dots: ["f", "f", "t"] },
  { d: 8, dots: ["f"] },
  { d: 9, dots: [] },
  { d: 10, dots: ["f", "g f"] },
  { d: 11, dots: ["t"] },
  { d: 12, dots: ["f"] },
];

function eventRow(time, title, sub) {
  return `<div class="erow"><span class="time">${time}</span><div class="ev"><div class="t">${title}</div><div class="s">${sub}</div></div></div>`;
}

function calendarPage() {
  const head = C
    ? `${appBar("December", { dropdown: true, trailing: ["today", "search"] })}
       <div class="chips"><span class="chip on">${icon("check", 18)}Agenda</span><span class="chip">Month</span><span class="chip">Goals</span>
       <span class="tonalbtn">${icon("plus", 20)}Event</span></div>`
    : `${topBar()}<div class="ph">${tile("calendar", "calendar", 20)}<h1>Calendar</h1>
         <span class="btn primary">${icon("plus", 18, { stroke: 2.25 })}Event</span></div>
       <div class="ph-sub">2 events today · 6 this week</div>
       <div class="views"><span class="on">Agenda</span><span>Month</span><span>Goals</span></div>`;
  const week = `<div class="week">
      ${C ? "" : `<div class="week-head"><h2>December 2026</h2><span class="pillbtn">Today</span>
        <span class="iconbtn" style="width:40px;height:40px">${icon("chevLeft", 20)}</span><span class="iconbtn" style="width:40px;height:40px">${icon("chevRight", 20)}</span></div>`}
      <div class="dow">${"SMTWTFS".split("").map((x) => `<span>${x}</span>`).join("")}</div>
      <div class="days">${WEEK.map((w) => `<span class="day ${w.cls || ""}"><b>${w.d}</b><span class="dots">${w.dots.map((k) => `<i class="${k}"></i>`).join("")}</span></span>`).join("")}</div>
    </div>${C ? '<div class="divider"></div>' : ""}`;
  return `${B ? '<div class="tint" data-sec="calendar"></div>' : ""}
  <div class="page-calendar" data-sec="calendar" style="position:relative;z-index:1">
    ${head}${week}
    <div class="agenda-day now">Today · Monday, Dec 7</div>
    ${eventRow("10:30 AM", "Team standup", `${icon("bell", 14)}Reminder 10:15 · Room 4B`)}
    ${eventRow("4:30 PM", "Dentist", `${icon("pin", 14)}2 Elm St`)}
    <div class="erow task"><span class="time">Due</span><div class="ev"><span class="check"></span>
      <div><div class="t" style="font-weight:500">Call the bank about the card</div><div class="s">Task · Today</div></div></div></div>
    <div class="agenda-day">Tuesday, Dec 8</div>
    ${eventRow("7:00 PM", "Yoga class", `${icon("pin", 14)}Riverside Studio`)}
    <div class="agenda-day">Thursday, Dec 10</div>
    ${eventRow("All day", "Mom’s birthday", `${icon("repeat", 14)}Every year`)}
  </div>`;
}

// ---------- The AI bar open, over Calendar, with half a sentence typed ----------
const TYPED = "Buy flowers for Lisa’s birthd";

function keyboard() {
  const k = (s, cls = "") => `<span class="key ${cls}">${s}</span>`;
  const sys = (name, size = 22) => icon(name, size, { look: "c" });
  return `<div class="kbd" style="position:absolute;left:0;right:0;bottom:0;z-index:35;height:296px">
    <div class="sugg"><span>birthd</span><span><b>birthday</b></span><span>birthday’s</span></div>
    <div class="krow">${"qwertyuiop".split("").map((c) => k(c)).join("")}</div>
    <div class="krow">${"asdfghjkl".split("").map((c) => k(c)).join("")}</div>
    <div class="krow">${k(sys("shift"), "fn")}${"zxcvbnm".split("").map((c) => k(c)).join("")}${k(sys("backspace"), "fn")}</div>
    <div class="krow">${k("?123", "fn")}${k(",", "sm")}${k("English", "space")}${k(".", "sm")}${k(sys("enter"), "enter")}</div>
    <div class="navrow">${sys("minimize", 24)}</div>
  </div>`;
}

function aiOpen() {
  return `<div class="scrim"></div>
  <div class="aisheet" style="bottom:296px">
    <div class="grab"></div>
    <div class="aihead"><span class="title">${spark(C ? 22 : 20)}Add a task</span>
      <span class="iconbtn">${icon("more", C ? 24 : 20)}</span><span class="iconbtn">${icon("minimize", C ? 24 : 22)}</span></div>
    <div class="aibody">${spark(C ? 48 : 44)}<div class="lead">Add a task from any screen</div>
      <div class="note">Send shows the task before it’s saved. Nothing leaves this phone.</div></div>
    <div class="composer"><div class="text">${TYPED}<span class="caret"></span></div><span class="send ready">${icon("send", 20, { stroke: 2.25 })}</span></div>
    <div class="foot">${icon("check", 14, { stroke: 2.5 })}Kept on this phone until you send it</div>
  </div>
  ${keyboard()}`;
}

// ---------- One phone, one sheet ----------
function phone(screen, theme) {
  const page = {
    home: () => homePage() + aiBar() + tabBar("home"),
    tasks: () => tasksPage() + aiBar() + tabBar("tasks"),
    calendar: () => calendarPage() + aiBar() + tabBar("calendar"),
    ai: () => calendarPage() + aiBar(TYPED) + tabBar("calendar") + aiOpen(),
  }[screen]();
  return `<div class="phone look-${LOOK} ${theme}"><div class="viewport">${page}</div>${statusBar()}<div class="gesture"></div></div>`;
}

const SHEETS = {
  a: {
    kicker: "Look A",
    title: "Twin",
    desc: "AI Multi’s own look on Android: its teal accent on a neutral canvas, Geist type, and the same top bar, tabs, + and AI bar. The phone and the web look like one product.",
    swatches: [["#0a6f68", "#3fc2b4", "Accent"], ["#f6f8f7", "#0a0f0e", "Canvas"], ["#ffffff", "#182221", "Cards"], ["#101a19", "#e3ebe9", "Text"]],
    type: "Geist",
  },
  b: {
    kicker: "Look B",
    title: "Elements",
    desc: "Look A, plus the medallion’s elements as section colors: Notes ice blue, Calendar rock gray, events magma red, Weekly Goals wood green. Home, Tasks, the + and the AI keep the teal; Home’s top glows in all four, and the logo is a tiny medallion.",
    swatches: [["#0a6f68", "#3fc2b4", "Home, Tasks"], ["#1d5fc6", "#8ab4ff", "Notes · ice"], ["#4d5a6b", "#aeb9c7", "Calendar · rock"], ["#b8400f", "#ff9466", "Events · magma"], ["#2b6a49", "#7fcc9d", "Goals · wood"]],
    type: "Geist",
  },
  c: {
    kicker: "Look C",
    title: "Android native",
    desc: "The same layout in stock Material 3: Roboto, Android’s navigation bar with its pill, tonal cards, square checkboxes and chips. On Android 12 and later the colors come from the phone’s wallpaper (shown: a blue wallpaper); older phones get Multi’s teal.",
    swatches: [["#415f91", "#aac7ff", "Wallpaper color (sample)"], ["#006a62", "#80d5ca", "Teal without wallpaper colors"], ["#f9f9ff", "#111318", "Surface"]],
    type: "Roboto",
  },
};

function render() {
  const s = SHEETS[LOOK];
  const cols = [["home", "Home", ""], ["tasks", "Tasks", ""], ["calendar", "Calendar", ""], ["ai", "AI bar open", " · on Calendar, half a sentence typed"]];
  const row = (theme) => `<div><div class="row-label">${theme === "light" ? "Light" : "Dark"}</div><div class="row">${cols
    .map(([screen, label, more]) => `<div><div class="cell-label">${label}<span>${more}</span></div>${phone(screen, theme)}</div>`)
    .join("")}</div></div>`;
  document.body.innerHTML = `<div class="sheet">
    <div class="sheet-head"><div><div class="sheet-kicker">Multi redesign · ${s.kicker} · #755</div><div class="sheet-title">${s.title}</div><div class="sheet-desc">${s.desc}</div></div>
      <div class="swatches">${s.swatches.map(([l, d, name]) => `<span class="swatch"><i class="split" style="--l:${l};--d:${d}"></i>${name}</span>`).join("")}
        <span class="swatch"><i style="background:#fff;display:grid;place-items:center;font:600 13px/1 '${s.type}'">Aa</i>${s.type}</span></div></div>
    <div class="rows">${row("light")}${row("dark")}</div></div>`;
}

render();
