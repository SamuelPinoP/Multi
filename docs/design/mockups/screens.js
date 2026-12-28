// Draws Multi's redesign mockups (#755), look A (Twin): AI Multi's tokens, type and phone layout.
// index.html?sheet=tabs | editors | menu | ai draws one sheet; with no sheet it draws all four.
// The data is made up but consistent from screen to screen: today is Monday, December 7, 2026,
// and the week runs from Sunday the 6th to Saturday the 12th, as Weekly Goals counts it. Home's
// numbers count the last seven days instead, from Tuesday the 1st to today (#903).
(() => {
  const LUCIDE = window.ICONS.lucide;
  const NAMES = {
    home: "house", tasks: "square-check-big", calendar: "calendar-days", projects: "folder-kanban", notes: "notebook-pen", goals: "target",
    trash: "trash-2", settings: "settings", menu: "menu", search: "search", plus: "plus", filter: "list-filter",
    more: "ellipsis", chevDown: "chevron-down", chevRight: "chevron-right", chevLeft: "chevron-left", send: "arrow-up",
    back: "arrow-left", flag: "flag", check: "check", close: "x", pin: "map-pin", bell: "bell", repeat: "repeat",
    backspace: "delete", shift: "arrow-big-up", enter: "corner-down-left", history: "history", newChat: "square-pen",
    status: "circle-dot", note: "file-text", linkedNote: "notebook-text", share: "share-2", files: "paperclip", voice: "audio-lines",
    restore: "rotate-ccw", external: "external-link", phone: "smartphone", info: "info", quote: "quote", desc: "align-left",
    theme: "sun-moon", day: "calendar", doneCircle: "circle-check", chats: "messages-square",
  };

  /** A Lucide icon, drawn as AI Multi draws them: 24-unit grid, round caps, current color. */
  function icon(name, size = 20, stroke = 2) {
    const nodes = LUCIDE[NAMES[name] || name];
    if (!nodes) return `<svg width="${size}" height="${size}"><rect width="${size}" height="${size}" fill="red"/></svg>`;
    const inner = nodes.map(([tag, attrs]) => `<${tag} ${Object.entries(attrs).map(([k, v]) => `${k}="${v}"`).join(" ")}/>`).join("");
    return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${stroke}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${inner}</svg>`;
  }

  /** AI Multi's spark: the big star in the accent, the small one in the AI spark color. */
  function spark(size = 22) {
    return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" aria-hidden="true"><path fill="var(--accent)" d="M10.5 4.5C11.2 10.1 12.9 11.8 18.5 12.5C12.9 13.2 11.2 14.9 10.5 20.5C9.8 14.9 8.1 13.2 2.5 12.5C8.1 11.8 9.8 10.1 10.5 4.5Z"/><path fill="var(--ai-spark)" d="M19 2.5C19.3 4.4 19.6 4.7 21.5 5C19.6 5.3 19.3 5.6 19 7.5C18.7 5.6 18.4 5.3 16.5 5C18.4 4.7 18.7 4.4 19 2.5Z"/></svg>`;
  }

  // ---------- The phone, its bars and the parts every screen shares ----------

  function statusBar() {
    const wifi = `<svg width="16" height="16" viewBox="0 0 24 24"><path fill="currentColor" d="M12 20.5 1.2 7.9C4.1 5.4 7.9 4 12 4s7.9 1.4 10.8 3.9z"/></svg>`;
    const signal = `<svg width="15" height="15" viewBox="0 0 24 24"><path fill="currentColor" d="M3 21h18V3z"/></svg>`;
    const battery = `<svg width="23" height="13" viewBox="0 0 23 13"><rect x=".75" y=".75" width="19" height="11.5" rx="3" fill="none" stroke="currentColor" stroke-width="1.5" opacity=".45"/><rect x="2.5" y="2.5" width="12" height="8" rx="1.5" fill="currentColor"/><rect x="21" y="4" width="1.6" height="5" rx=".8" fill="currentColor" opacity=".45"/></svg>`;
    return `<div class="statusbar"><span>10:15</span><span class="cam"></span><span class="sys">${wifi}${signal}${battery}</span></div>`;
  }

  function phone(screen, theme) {
    return `<div class="phone ${theme}"><div class="viewport">${screen}</div>${statusBar()}<div class="gesture"></div></div>`;
  }

  /** The top bar: the menu, Multi's mark, search (#765) and who is signed in (#895). */
  function topBar() {
    return `<header class="topbar"><span class="iconbtn ink">${icon("menu", 22)}</span>`
      + `<span class="brand"><img src="../logo.svg" alt="">AI Multi</span><span class="spacer"></span>`
      + `<span class="iconbtn ink">${icon("search", 21)}</span><span class="iconbtn"><span class="me">A</span></span></header>`;
  }

  const TABS = [["home", "Home"], ["tasks", "Tasks"], null, ["calendar", "Calendar"], ["projects", "Projects"]];

  /** The tabs, with the + in the middle, as on the web (#897). `active` is a tab's name, or nothing on a page from the menu. */
  function tabBar(active) {
    return `<nav class="tabbar">${TABS.map((tab) => {
      if (!tab) return `<div class="plusbtn">${icon("plus")}</div>`;
      const on = tab[1] === active;
      return `<div class="tab${on ? " on" : ""}">${icon(tab[0])}<span>${tab[1]}</span></div>`;
    }).join("")}</nav>`;
  }

  const DRAFT = "Buy flowers for Lisa’s birthd";

  /** The round button beside the text: the microphone while there's none, and the arrow that sends once there is (#899). */
  function roundButton(hasText) {
    return hasText ? `<span class="send ready">${icon("send", 20, 2.25)}</span>` : `<span class="send mic">${icon("mic", 21)}</span>`;
  }

  /** The AI bar resting above the tabs: its placeholder, or the text kept from before (#757). */
  function aiBar(text) {
    return `<div class="aibar">${spark(22)}<span class="ph-text${text ? " typed" : ""}">${text || "Add a task…"}</span>`
      + `${roundButton(!!text)}</div>`;
  }

  function aiButton() {
    return `<div class="aifab">${spark(26)}</div>`;
  }

  function header(title, action, sub) {
    return `<div class="ph"><h1>${title}</h1>${action || ""}</div>${sub ? `<div class="ph-sub">${sub}</div>` : ""}`;
  }

  function addButton(label) {
    return `<span class="btn quiet sm">${icon("plus", 16, 2.25)}${label}</span>`;
  }

  function keyboard(words) {
    const keys = (letters) => [...letters].map((c) => `<span class="key">${c}</span>`).join("");
    return `<div class="kbd"><div class="sugg">${words.map((w, i) => `<span>${i === 1 ? `<b>${w}</b>` : w}</span>`).join("")}</div>`
      + `<div class="krow">${keys("qwertyuiop")}</div>`
      + `<div class="krow">${keys("asdfghjkl")}</div>`
      + `<div class="krow"><span class="key fn">${icon("shift", 20)}</span>${keys("zxcvbnm")}<span class="key fn">${icon("backspace", 20)}</span></div>`
      + `<div class="krow"><span class="key fn">?123</span><span class="key sm">,</span><span class="key space">English</span><span class="key sm">.</span><span class="key enter">${icon("enter", 20)}</span></div>`
      + `<div class="navrow">${icon("chevDown", 18)}</div></div>`;
  }

  // ---------- Tasks ----------

  const PRIO = { High: "high", Medium: "med", Low: "" };

  /** A task row. `when` is [text, kind], kind being overdue, today, soon or nothing. */
  function taskRow(title, when, prio, extra = "") {
    const due = when ? `<span class="${when[1] || ""}">${when[0]}</span>` : "";
    return `<div class="trow"><span class="check${when && when[1] === "overdue" ? " danger" : ""}"></span>`
      + `<div class="body"><div class="t">${title}</div><div class="s">${due}${extra}</div></div>`
      + `${prio ? `<span class="prio ${PRIO[prio]}">${prio}</span>` : ""}</div>`;
  }

  const OVERDUE = taskRow("Pay the electricity bill", ["Yesterday", "overdue"], "High");
  const TODAY = [
    taskRow("Call the bank about the card", ["Today", "today"], "Medium"),
    taskRow("Return the library books", ["Today", "today"]),
    taskRow("Buy groceries", ["Today", "today"], "Low"),
  ];
  const UPCOMING = [
    taskRow("Renew the car insurance", ["Fri, Dec 11", "soon"], "Medium"),
    taskRow("Plan Lisa’s birthday dinner", ["Sat, Dec 19"]),
  ];

  function taskList() {
    return `<div class="list">`
      + `<div class="group danger">Overdue <span class="n">1</span></div>${OVERDUE}`
      + `<div class="group">Today <span class="n">3</span></div>${TODAY.join("")}`
      + `<div class="group">Upcoming <span class="n">2</span></div>`
      + UPCOMING.join("")
      + `<div class="group"><span class="chev">${icon("chevRight", 16, 2.25)}</span>Done <span class="n">9</span></div>`
      + `</div>`;
  }

  function tasksPage(bar = aiBar()) {
    return topBar()
      + header("Tasks", `<span class="iconbtn ink">${icon("filter", 21)}</span>`, "6 open · 1 overdue")
      + `<div class="segmented"><span class="on">All</span><span>Active</span><span>Done</span></div>`
      + taskList() + bar + tabBar("Tasks");
  }

  function taskEditor() {
    return tasksPage() + `<div class="scrim"></div><div class="fsheet">`
      + `<div class="grab"></div>`
      + `<div class="fhead"><span class="title">New task</span><span class="iconbtn">${icon("close", 20)}</span></div>`
      + `<div class="ftitle">Book the car service</div>`
      + `<div class="fdesc">Before the trip on the 19th. Ask them to check the brakes.</div>`
      + `<div class="props"><span class="prop set">${icon("day", 17)}Thu, Dec 10</span>`
      + `<span class="prop warn">${icon("flag", 17)}Medium</span>`
      + `<span class="prop">${icon("status", 17)}To do</span></div>`
      + `<div class="ffoot"><span class="note">Closing keeps your draft.</span>`
      + `<span class="btn quiet">Discard</span><span class="btn primary">Create task</span></div></div>`;
  }

  // ---------- Home ----------

  function home() {
    /** One of the numbers over its bars: a bar for each of the last seven days, today's last. */
    const stat = (label, n, days, danger = "") => `<div><div class="stat-label">${label}</div><div class="stat-num ${danger}">${n}</div>`
      + `<div class="bars">${days.map((d, i) => `<i class="${i === 6 ? "on" : ""}" style="height:${Math.max(2, 20 * d / Math.max(...days))}px"></i>`).join("")}</div></div>`;
    return topBar() + `<div class="page stack">`
      + `<div class="daytop"><h1>Monday, Dec 7</h1><p>3 tasks due today and <b>1 overdue</b>.</p></div>`
      + `<div class="card nownext">`
      + `<div class="halves"><div><div class="kicker">Now</div><div class="nn-title">Pay the electricity bill</div><div class="nn-sub">Top of your list · <b>Yesterday</b></div></div>`
      + `<div><div class="kicker">Next</div><div class="nn-title">Team standup</div><div class="nn-sub">10:30 AM · in 15 min</div><div class="nn-sub">Then Dentist, 4:30 PM</div></div></div>`
      + `<div class="suggested"><div class="kicker">${icon("compass", 14)}Suggested next</div><div class="nn-title">Call the bank about the card</div>`
      + `<div class="nn-sub">Due today; schedule it before flexible work.</div><span class="nn-button">Start</span></div>`
      + `</div>`
      + `<div class="card stats">`
      + stat("Due today", 3, [1, 0, 2, 1, 0, 1, 3]) + stat("Overdue", 1, [0, 1, 0, 0, 0, 0, 1], "danger")
      + stat("Done this week", 6, [0, 1, 0, 2, 0, 1, 2])
      + `</div>`
      + `<div class="card quickadd"><span class="plus">${icon("plus", 20, 2.25)}</span><span>Add a task</span>`
      + `<span class="tools"><span>${icon("day", 19)}</span><span>${icon("flag", 19)}</span></span></div>`
      + `<div class="card"><div class="card-head"><h3>Focus</h3><a>All tasks</a></div>${OVERDUE}${TODAY.join("")}${UPCOMING.join("")}</div>`
      + `<div class="card"><div class="card-head"><h3>This week</h3><a>Weekly Goals</a></div>`
      + homeGoal("Run 3× a week", 1, 3) + homeGoal("Read 20 pages", 2, 7) + `</div>`
      + `</div>` + aiBar() + tabBar("Home");
  }

  function homeGoal(name, done, of) {
    const pips = Array.from({ length: of }, (_, i) => `<i class="${i < done ? "on" : ""}"></i>`).join("");
    return `<div class="goal"><span class="name">${name}</span><span class="pips">${pips}</span><span class="count">${done}/${of}</span></div>`;
  }

  // ---------- Calendar ----------

  const DOW = ["S", "M", "T", "W", "T", "F", "S"];

  /** Dots under a day: f an event (filled), t a task (a ring), g a goal done (filled, green). */
  function dots(list) {
    return `<span class="dots">${(list || "").split("").map((d) => `<i class="${{ f: "f", t: "t", g: "g f" }[d]}"></i>`).join("")}</span>`;
  }

  function calendarTop(view) {
    return topBar()
      + header("Calendar", addButton("Event"), "2 events today · 5 this week")
      + `<div class="views">${["Agenda", "Month", "Goals"].map((v) => `<span class="${v === view ? "on" : ""}">${v}</span>`).join("")}</div>`;
  }

  function monthHead() {
    return `<div class="week-head"><h2>December 2026</h2><span class="pillbtn">Today</span>`
      + `<span class="iconbtn ink">${icon("chevLeft", 20)}</span><span class="iconbtn ink">${icon("chevRight", 20)}</span></div>`
      + `<div class="dow">${DOW.map((d) => `<span>${d}</span>`).join("")}</div>`;
  }

  /** An agenda row: the start time (optional, #769) or "All day" on the left, then the event's card. */
  function eventRow(time, title, parts) {
    return `<div class="erow"><span class="time">${time}</span><div class="ev"><div class="t">${title}</div>`
      + `<div class="s">${parts.join(`<span class="sep">·</span>`)}</div></div></div>`;
  }

  /** A task on its due day, when Settings shows tasks on the calendar. */
  function taskOnDay(title, time = "") {
    return `<div class="erow task"><span class="time">${time}</span><div class="ev"><span class="check"></span><span class="t">${title}</span><span class="kind">Task</span></div></div>`;
  }

  const STANDUP = eventRow("10:30 AM", "Team standup", [`${icon("bell", 14)}10:15 AM`, `${icon("repeat", 14)}Every Monday`]);
  const DENTIST = eventRow("4:30 PM", "Dentist", [`${icon("bell", 14)}4:00 PM`, `${icon("pin", 14)}2 Elm St`]);

  function calendarPage(bar = aiBar()) {
    const week = [[6, "t", "past"], [7, "fft", "sel"], [8, "f"], [9, ""], [10, "f"], [11, "t"], [12, "f"]];
    return calendarTop("Agenda")
      + `<div class="week">${monthHead()}<div class="days">${week.map(([n, d, cls]) => `<div class="day ${cls || ""}"><b>${n}</b>${dots(d)}</div>`).join("")}</div></div>`
      + `<div class="agenda-day now">Today · Monday, Dec 7</div>`
      + STANDUP + DENTIST
      + taskOnDay("Call the bank about the card", "Due")
      + taskOnDay("Return the library books")
      + taskOnDay("Buy groceries")
      + `<div class="agenda-day">Tuesday, Dec 8</div>`
      + eventRow("6:30 PM", "Yoga class", [`${icon("pin", 14)}Riverside Studio`])
      + `<div class="agenda-day">Thursday, Dec 10</div>`
      + eventRow("All day", "Book club", [`${icon("repeat", 14)}Every other Thursday`])
      + bar + tabBar("Calendar");
  }

  /** The month from Sunday, November 29 to Saturday, January 2. */
  function monthGrid(marks, selected) {
    const cells = [];
    for (let i = 0; i < 35; i++) {
      const date = new Date(2026, 10, 29 + i);
      const n = date.getDate();
      const inMonth = date.getMonth() === 11;
      const key = inMonth ? String(n) : `${date.getMonth() === 10 ? "nov" : "jan"}${n}`;
      const cls = [!inMonth ? "out" : inMonth && n < 7 ? "past" : "", n === selected && inMonth ? "sel" : "", n === 7 && inMonth && selected !== 7 ? "today" : ""];
      cells.push(`<div class="day ${cls.join(" ")}"><b>${n}</b>${dots(marks[key])}</div>`);
    }
    return `<div class="mgrid">${cells.join("")}</div>`;
  }

  const EVENT_MARKS = { nov30: "f", 6: "t", 7: "fft", 8: "f", 10: "f", 11: "t", 12: "f", 14: "f", 19: "t", 21: "f", 24: "f", 25: "f", 28: "f" };

  function monthPage() {
    return calendarTop("Month")
      + `<div class="week">${monthHead()}${monthGrid(EVENT_MARKS, 7)}</div>`
      + `<div class="agenda-day now">Today · Monday, Dec 7</div>`
      + STANDUP + DENTIST
      + taskOnDay("Call the bank about the card", "Due")
      + aiBar() + tabBar("Calendar");
  }

  const GOAL_MARKS = { nov30: "g", 1: "gg", 2: "g", 3: "ggg", 4: "g", 5: "gg", 6: "gg", 7: "g" };

  function goalsCalendarPage() {
    return calendarTop("Goals")
      + `<div class="week">${monthHead()}${monthGrid(GOAL_MARKS, 6)}</div>`
      + `<div class="agenda-day">Goals done on Sunday, Dec 6</div>`
      + `<div class="card gdone">`
      + goalDone("Run 3× a week", "1 of 3 this week")
      + goalDone("Read 20 pages every day", "2 of 7 this week")
      + `</div>`
      + aiBar() + tabBar("Calendar");
  }

  function goalDone(name, progress) {
    return `<div class="trow"><span class="okdot">${icon("check", 14, 3)}</span><div class="body"><div class="t">${name}</div><div class="s">${progress}</div></div></div>`;
  }

  function eventEditor() {
    return calendarPage() + `<div class="scrim"></div><div class="fsheet">`
      + `<div class="grab"></div>`
      + `<div class="fhead"><span class="title">New event</span><span class="iconbtn">${icon("close", 20)}</span></div>`
      + `<div class="ftitle">Dentist</div>`
      + `<div class="fdesc">Bring the insurance card.</div>`
      + `<div class="frows">`
      + `<div class="frow">${icon("day", 20)}<div class="v">Monday, December 7<small>Doesn’t repeat</small></div>${icon("chevRight", 18)}</div>`
      + `<div class="frow">${icon("clock", 20)}<div class="v">4:30 PM<small>Starts (optional)</small></div>${icon("close", 18)}</div>`
      + `<div class="frow">${icon("bell", 20)}<div class="v">Reminder<small>4:00 PM</small></div><span class="toggle on"></span></div>`
      + `<div class="frow">${icon("pin", 20)}<div class="v">2 Elm St</div><span class="link">Open in Maps${icon("external", 15)}</span></div>`
      + `<div class="frow">${icon("linkedNote", 20)}<div class="v">Dentist questions<small>Note</small></div>${icon("chevRight", 18)}</div>`
      + `</div>`
      + `<div class="ffoot"><span class="note">Closing keeps your draft.</span>`
      + `<span class="btn quiet">Discard</span><span class="btn primary">Save event</span></div></div>`;
  }

  // ---------- Notes ----------

  function noteCard(title, text, meta, chip) {
    return `<div class="card note"><div class="t">${title}</div><div class="x">${text}</div>`
      + `<div class="m">${meta}${chip || ""}</div></div>`;
  }

  function notesPage(bar = aiBar()) {
    return topBar() + header("Notes", addButton("Note"), "14 notes")
      + `<div class="notes">`
      + noteCard("Dentist questions", "Is the night guard still needed? Ask whether the crown on the left side needs redoing before the trip.", "Edited today", `<span class="chip accent">${icon("day", 13)}Event · Dentist</span>`)
      + noteCard("Lisa’s birthday ideas", "Dinner on Saturday the 19th at the Italian place on Elm. Book a table for six by Wednesday, and ask for the corner by the window.", "Edited Dec 5")
      + noteCard("Lease renewal", "The landlord’s letter: the new rent starts in February, the deposit stays the same, and the parking spot is no longer included.", "Edited Dec 2", `<span class="chip">${icon("note", 13)}File</span>`)
      + noteCard("Reading list", "Two novels for the holidays, the gardening book Mom lent me, and the history of maps Dad keeps talking about.", "Edited Nov 28")
      + noteCard("Grocery staples", "Oats, eggs, spinach, rice, coffee, lemons, olive oil, yogurt, frozen berries.", "Edited Nov 20")
      + `</div>` + bar + tabBar();
  }

  function noteEditor() {
    return `<header class="notebar"><span class="iconbtn ink">${icon("back", 22)}</span><span class="spacer"></span>`
      + `<span class="saved">${icon("check", 15, 2.5)}Saved</span>`
      + `<span class="iconbtn ink">${icon("share", 20)}</span><span class="iconbtn ink">${icon("more", 21)}</span></header>`
      + `<div class="editor"><h1>Lisa’s birthday ideas</h1><div class="meta"><span class="linked">${icon("calendar", 15)}Lisa’s birthday, Dec 19</span></div><div class="text">`
      + `<p>Dinner on Saturday the 19th at the Italian place on Elm. Book a table for six by Wednesday, and ask for the corner by the window.</p>`
      + `<p>Gift: the ceramics class she keeps mentioning, or a good pair of gardening gloves and a new trowel. Flowers on the day, peonies if they have them.</p>`
      + `<p>Ask Mom to bring the photo album from the beach trip, and get everyone to sign a card before<span class="caret"></span></p>`
      + `</div></div><div class="notetools"><span class="iconbtn">${icon("files", 20)}</span><span class="iconbtn">${icon("mic", 21)}</span>`
      + `<span class="voice">${icon("voice", 18)}Voice note</span></div>` + keyboard(["the", "Saturday", "dinner"]);
  }

  // ---------- The menu and its pages ----------

  /** AI Multi's menu on a phone, with the pages that the app has (#901). */
  function menuOverHome() {
    const item = (name, label, end = "", on = "") => `<div class="nav-item ${on}">${icon(name, 16)}<span class="name">${label}</span>${end}</div>`;
    const count = (n) => `<span class="n">${n}</span>`;
    const project = (color, name, n, dot = "") => `<div class="nav-item project"><i class="color" style="background:${color}"></i>`
      + `<span class="name">${name}${dot}</span>${count(n)}<span class="arrow">${icon("chevRight", 14)}</span></div>`;
    return home() + `<div class="scrim"></div><nav class="drawer">`
      + `<div class="dhead"><img src="../logo.svg" alt=""><span class="name">AI Multi</span><span class="dbtn">${icon("close", 16)}</span></div>`
      + `<div class="dnew"><span class="new">${icon("plus", 16)}New task</span><span class="tile">${spark(18)}</span></div>`
      + item("home", "Home", "", "on") + item("chats", "Chats", `<span class="unread">1</span>`) + item("tasks", "Tasks", count(6))
      + `<div class="nav-label">Work</div>` + item("calendar", "Calendar") + item("notes", "Notes")
      + `<div class="nav-label">Projects${icon("plus", 14)}</div>`
      + project("#2563eb", "Ski trip", 2, `<i class="dot"></i>`) + project("#0f9488", "House", 3)
      + `<div class="nav-label">Tools</div>` + item("goals", "Goals")
      + `<div class="dwho"><span class="me">A</span><div class="name"><div class="t">Ana Ruiz</div><div class="s">Settings and theme</div></div>`
      + `<span class="dbtn">${icon("trash", 16)}</span></div></nav>`;
  }

  /** A goal's card. `days` has one letter per day from Sunday: C done, M missed, - nothing yet. Today is Monday. */
  function goalCard(name, why, done, of, days) {
    const chips = [...days].map((d, i) => {
      const cls = [d === "C" ? "done" : d === "M" ? "missed" : "", i === 1 ? "today" : ""].join(" ");
      return `<span class="dc ${cls}">${DOW[i]}</span>`;
    }).join("");
    return `<div class="card goalcard"><div class="top"><span class="name">${name}</span><span class="count">${done} <small>of ${of}</small></span></div>`
      + `<div class="why">${why}</div><div class="daychips">${chips}</div></div>`;
  }

  function weeklyGoals() {
    return topBar() + header("Weekly Goals", addButton("Goal"), `Dec 6 – 12 · 6 days left<a>Past weeks${icon("chevRight", 16)}</a>`)
      + `<div class="goals">`
      + `<div class="mindset">${icon("quote", 20)}<div><div class="k">Mindset</div><p>Small steps every day. Done beats perfect.</p></div></div>`
      + goalCard("Run 3× a week", "For energy, and to sleep better.", 1, 3, "C------")
      + goalCard("Read 20 pages every day", "Two books before the new year.", 2, 7, "CC-----")
      + goalCard("Meditate 5× a week", "Ten minutes before work.", 0, 5, "M------")
      + goalCard("Gym 2× a week", "Strength for the ski trip.", 0, 2, "-------")
      + `</div>` + aiBar() + tabBar();
  }

  function trashRow(kind, title, what, left, warn) {
    const kindIcon = { Note: "note", Task: "tasks", Event: "calendar" }[kind];
    return `<div class="trow"><span class="ticon">${icon(kindIcon, 18)}</span>`
      + `<div class="body"><div class="t">${title}</div><div class="s">${kind}${what ? ` · ${what}` : ""} · <span class="${warn ? "soon" : ""}">${left}</span></div></div>`
      + `<span class="btn quiet sm">${icon("restore", 15)}Restore</span></div>`;
  }

  function trashPage() {
    return topBar() + header("Trash", `<span class="btn danger">Empty trash</span>`, "Deleted items stay 30 days, then they’re gone for good.")
      + `<div class="segmented"><span class="on">All</span><span>Notes</span><span>Events</span><span>Tasks</span></div>`
      + `<div class="list trash">`
      + trashRow("Note", "Old packing list", "", "29 days left")
      + trashRow("Task", "Book the hotel", "", "26 days left")
      + trashRow("Event", "Piano lessons", "", "20 days left")
      + trashRow("Note", "Lease questions", "", "9 days left")
      + trashRow("Note", "Summer recipes", "", "3 days left", true)
      + `</div>` + aiBar() + tabBar();
  }

  function settingsPage() {
    const seg = (options, on) => `<span class="segmented sm">${options.map((o) => `<span class="${o === on ? "on" : ""}">${o}</span>`).join("")}</span>`;
    return topBar() + header("Settings")
      + `<div class="slabel">Appearance</div><div class="card scard">`
      + `<div class="srow">${icon("theme", 20)}<div class="v">Theme</div>${seg(["System", "Light", "Dark"], "System")}</div></div>`
      + `<div class="slabel">AI bar</div><div class="card scard">`
      + `<div class="srow">${spark(20)}<div class="v">On pages</div>${seg(["Bar", "Button", "Hidden"], "Bar")}</div>`
      + `<div class="srow sub"><div class="v"><small>When it’s hidden, the + in the tabs still adds a task.</small></div></div></div>`
      + `<div class="slabel">Calendar</div><div class="card scard">`
      + `<div class="srow">${icon("tasks", 20)}<div class="v">Show tasks on the calendar<small>On their due day</small></div><span class="toggle on"></span></div></div>`
      + `<div class="slabel">About</div><div class="card scard">`
      + `<div class="srow">${icon("info", 20)}<div class="v">Multi<small>Version 1.0</small></div></div>`
      + `<div class="srow">${icon("phone", 20)}<div class="v">Everything stays on this phone<small>Notes, tasks, events and goals are saved only here.</small></div></div></div>`
      + aiBar() + tabBar();
  }

  // ---------- The AI bar's states ----------

  function aiHead() {
    return `<div class="grab"></div><div class="aihead"><span class="title">${spark(20)}Add a task</span>`
      + `<span class="iconbtn">${icon("more", 20)}</span><span class="iconbtn">${icon("chevDown", 21)}</span></div>`;
  }

  /** The microphone's panel over the bar (#899): the words that are sure in ink, and the ones that may still change in muted. */
  function aiListening() {
    const bars = [16, 24, 8, 23, 14, 20, 22, 13, 24, 10, 22, 19, 14, 24];
    return tasksPage() + `<div class="scrim light"></div><div class="listening">`
      + `<div class="top">${icon("mic", 18)}<span>Listening</span><div class="wave">${bars.map((height) => `<i style="height:${height}px"></i>`).join("")}</div></div>`
      + `<div class="words">Buy flowers for Lisa’s birthday <span>and call the…</span></div>`
      + `<div class="acts"><span class="btn quiet">Cancel</span><span class="stop">${icon("square", 17)}</span></div></div>`;
  }

  function aiTyping() {
    return calendarPage("") + `<div class="scrim"></div><div class="aisheet kb">${aiHead()}`
      + `<div class="aibody">${spark(44)}<div class="lead">Add a task from any screen</div>`
      + `<div class="note">Send shows the task before it’s saved. Everything stays on this phone.</div></div>`
      + `<div class="composer focus"><div class="text">${DRAFT}<span class="caret"></span></div>${roundButton(true)}</div>`
      + `<div class="foot">${icon("check", 14, 2.5)}Your text stays here until the task is saved.</div></div>`
      + keyboard(["birthd", "birthday", "birthday’s"]);
  }

  function aiSent() {
    return calendarPage("") + `<div class="scrim"></div><div class="aisheet">${aiHead()}`
      + `<div class="thread"><div class="bubble">Buy flowers for Lisa’s birthday</div>`
      + `<div class="card proposal"><div class="k">${spark(16)}New task</div><div class="t">Buy flowers for Lisa’s birthday</div>`
      + `<div class="props"><span class="prop">${icon("day", 16)}No date</span><span class="prop">${icon("flag", 16)}No priority</span></div>`
      + `<div class="acts"><span class="btn quiet sm">Edit</span><span class="btn primary sm">Save task</span></div></div></div>`
      + `<div class="composer"><div class="text placeholder">Add a task…</div>${roundButton(false)}</div>`
      + `<div class="foot">${icon("info", 14)}Not saved yet. It waits here until you save it.</div></div>`;
  }

  function aiPage() {
    return topBar()
      + `<div class="chathead"><span class="iconbtn">${icon("history", 20)}</span><span class="title">Plan the week</span>`
      + `<span class="iconbtn">${icon("newChat", 20)}</span><span class="iconbtn">${icon("more", 20)}</span></div>`
      + `<div class="thread"><div class="bubble">What’s left for this week?</div>`
      + `<div class="answer">${spark(22)}<div>Six open tasks. Three are due today, and the electricity bill is overdue since yesterday:`
      + `<ul><li>Pay the electricity bill</li><li>Call the bank about the card</li><li>Return the library books</li><li>Buy groceries</li></ul>`
      + `<p class="more">Renew the car insurance is due Friday. Want me to move the library books to tomorrow?</p></div></div></div>`
      + `<div class="pagecomposer"><div class="composer"><div class="text placeholder">Create a task, ask, or create an event</div>`
      + `${roundButton(false)}</div></div>`
      + tabBar();
  }

  // ---------- The sheets ----------

  const SHEETS = {
    tabs: {
      title: "The tabs",
      desc: "Home, Tasks and Calendar, and Notes from the menu, over the tabs: Home, Tasks, the +, Calendar and Projects, as on the web (#897). The AI bar rests above them. Colors, type and shapes are AI Multi’s.",
      cells: [
        ["Home", "today at a glance (#760)", home],
        ["Tasks", "overdue, today, upcoming", () => tasksPage()],
        ["Calendar", "Agenda: events and tasks by day", () => calendarPage()],
        ["Notes", "the list, in the menu (#762)", () => notesPage()],
      ],
    },
    editors: {
      title: "Editors and the calendar’s views",
      desc: "Tasks and events open in a sheet over the page they came from; a note opens as its own page. While the keyboard is up, the tabs and the AI bar step aside.",
      cells: [
        ["Task editor", "the + or a task (#734)", taskEditor],
        ["Calendar", "Month", monthPage],
        ["Calendar", "Goals: the days goals were done", goalsCalendarPage],
        ["Event editor", "everything events have today", eventEditor],
        ["Note editor", "typing", noteEditor],
      ],
    },
    menu: {
      title: "The menu and its pages",
      desc: "☰ opens the menu, which is AI Multi’s own, with the pages that the app has (#901). Notes, Weekly Goals and Trash live there, and Settings on the sheet that the account opens; on those pages no tab is lit.",
      cells: [
        ["Menu", "over Home", menuOverHome],
        ["Weekly Goals", "this week (#763)", weeklyGoals],
        ["Trash", "notes, events and tasks (#764)", trashPage],
        ["Settings", "theme, AI bar, calendar", settingsPage],
      ],
    },
    ai: {
      title: "The AI bar",
      desc: "Phase 1 adds tasks on the phone alone (#759): a tap opens the bar over the page, Send shows the task before it’s saved, and the text is kept until then, on every screen. With no text, the arrow is a microphone (#899). Phase 2 adds the AI page (#766).",
      cells: [
        ["Listening", "over Tasks, from the microphone (#899)", aiListening],
        ["Typing", "opened from Calendar", aiTyping],
        ["Sent", "the task before it’s saved", aiSent],
        ["Text kept", "closed, then on Tasks", () => tasksPage(aiBar(DRAFT))],
        ["Minimized", "the ✦ button", () => notesPage(aiButton())],
        ["AI page", "Phase 2, the look only", aiPage],
      ],
    },
  };

  const ORDER = ["tabs", "editors", "menu", "ai"];

  function drawSheet(key) {
    const sheet = SHEETS[key];
    const number = ORDER.indexOf(key) + 1;
    const row = (theme) => `<div><div class="row-label">${theme === "light" ? "Light" : "Dark"}</div><div class="row">`
      + sheet.cells.map(([name, note, draw]) => `<div><div class="cell-label">${name} <span>· ${note}</span></div>${phone(draw(), theme)}</div>`).join("")
      + `</div></div>`;
    return `<section class="sheet"><div class="sheet-head"><div class="sheet-kicker">Multi’s redesign · ${number} of 4</div>`
      + `<div class="sheet-title">${sheet.title}</div><div class="sheet-desc">${sheet.desc}</div></div>`
      + `<div class="rows">${row("light")}${row("dark")}</div></section>`;
  }

  const wanted = new URLSearchParams(location.search).get("sheet");
  document.body.innerHTML = (SHEETS[wanted] ? [wanted] : ORDER).map(drawSheet).join("");
})();
