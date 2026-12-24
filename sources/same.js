// Draws the designs for "AI Multi is the same on the web and on Android": index.html?sheet=header | account | ai | home | note | voice | signin
// The people, tasks and projects are made up. Today is Wednesday, December 23, 2026.
(() => {
  const LUCIDE = window.ICONS;
  function icon(name, size = 20, stroke = 2) {
    const nodes = LUCIDE[name];
    if (!nodes) return `<svg width="${size}" height="${size}"><rect width="${size}" height="${size}" fill="red"/></svg>`;
    const inner = nodes.map(([tag, attrs]) => `<${tag} ${Object.entries(attrs).map(([k, v]) => `${k}="${v}"`).join(" ")}/>`).join("");
    return `<svg width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${stroke}" stroke-linecap="round" stroke-linejoin="round">${inner}</svg>`;
  }
  const spark = (size = 22) => `<svg width="${size}" height="${size}" viewBox="0 0 24 24"><path fill="var(--accent)" d="M10.5 4.5C11.2 10.1 12.9 11.8 18.5 12.5C12.9 13.2 11.2 14.9 10.5 20.5C9.8 14.9 8.1 13.2 2.5 12.5C8.1 11.8 9.8 10.1 10.5 4.5Z"/><path fill="var(--ai-spark)" d="M19 2.5C19.3 4.4 19.6 4.7 21.5 5C19.6 5.3 19.3 5.6 19 7.5C18.7 5.6 18.4 5.3 16.5 5C18.4 4.7 18.7 4.4 19 2.5Z"/></svg>`;
  const google = `<svg width="20" height="20" viewBox="0 0 48 48"><path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 13 4 4 13 4 24s9 20 20 20 20-9 20-20c0-1.3-.1-2.4-.4-3.5z"/><path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3.1 0 5.8 1.2 7.9 3.1l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z"/><path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2C29.2 35.1 26.7 36 24 36c-5.2 0-9.6-3.3-11.3-7.9l-6.5 5C9.5 39.6 16.2 44 24 44z"/><path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3c-.8 2.2-2.2 4.2-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z"/></svg>`;

  // ---------- The phone ----------
  function statusBar() {
    return `<div class="statusbar"><span>9:41</span><span class="cam"></span><span class="sys"><svg width="16" height="16" viewBox="0 0 24 24"><path fill="currentColor" d="M12 20.5 1.2 7.9C4.1 5.4 7.9 4 12 4s7.9 1.4 10.8 3.9z"/></svg><svg width="15" height="15" viewBox="0 0 24 24"><path fill="currentColor" d="M3 21h18V3z"/></svg><svg width="23" height="13" viewBox="0 0 23 13"><rect x=".75" y=".75" width="19" height="11.5" rx="3" fill="none" stroke="currentColor" stroke-width="1.5" opacity=".45"/><rect x="2.5" y="2.5" width="14" height="8" rx="1.5" fill="currentColor"/><rect x="21" y="4" width="1.6" height="5" rx=".8" fill="currentColor" opacity=".45"/></svg></span></div>`;
  }
  const phone = (screen, theme = "light") => `<div class="phone ${theme}"><div class="viewport">${screen}</div>${statusBar()}<div class="gesture"></div></div>`;
  const cropTop = (screen, theme = "light", height = 250, width = 412) => `<div class="crop ${theme}" style="height:${height}px;width:${width}px"><div class="viewport">${screen}</div>${statusBar()}</div>`;
  const cropBottom = (screen, theme = "light", height = 232) => `<div class="crop bottom ${theme}" style="height:${height}px">${screen}<div class="gesture"></div></div>`;

  const avatar = (size = "", letter = "A") => `<span class="avatar ${size}">${letter}</span>`;
  const nobody = (size = "") => `<span class="avatar none ${size}">${icon("user-round", size === "l" ? 24 : 17)}</span>`;
  const menuBtn = `<span class="iconbtn ink">${icon("menu", 22)}</span>`;
  const searchBtn = `<span class="iconbtn ink">${icon("search", 21)}</span>`;
  const brand = `<span class="brand"><img src="logo.svg" alt="">AI Multi</span>`;

  /** The top bar in each design: a, b or c, for someone signed in, not signed in, or a guest on the web. */
  function topBar(who = "in", design = "a") {
    if (design === "b") {
      const line = { in: "Ana Ruiz", out: `Not signed in · <a>Sign in</a>`, guest: `Guest · <a>Sign up</a>` }[who];
      return `<header class="topbar">${menuBtn}<span class="brand2"><img src="logo.svg" alt=""><span><b>AI Multi</b><small>${line}</small></span></span><span class="spacer"></span>${searchBtn}</header>`;
    }
    const pill = { out: `<span class="pill">Sign in</span>`, guest: `<span class="pill">Sign up</span>` }[who];
    if (design === "c") {
      return `<header class="topbar"><span class="avbtn">${who === "in" ? avatar() : who === "guest" ? `<span class="avatar" style="background:#475569">G</span>` : nobody()}</span>${brand}<span class="spacer"></span>${searchBtn}${pill || ""}</header>`;
    }
    return `<header class="topbar">${menuBtn}${brand}<span class="spacer"></span>${searchBtn}${pill || `<span class="avbtn">${avatar()}</span>`}</header>`;
  }

  const TABS = [["house", "Home"], ["square-check-big", "Tasks"], null, ["calendar-days", "Calendar"], ["folder-kanban", "Projects"]];
  const tabBar = (active = "Home") => `<nav class="tabbar">${TABS.map((tab) => {
    if (!tab) return `<div class="plusbtn">${icon("plus", 24, 2.25)}</div>`;
    const on = tab[1] === active;
    return `<div class="tab${on ? " on" : ""}">${icon(tab[0], 22, on ? 2.25 : 1.9)}<span>${tab[1]}</span></div>`;
  }).join("")}</nav>`;

  const ASK = "Create a task, ask, or create an event";
  const aiBar = (text = "", placeholder = ASK) => `<div class="aibar">${spark(22)}<span class="ph-text${text ? " typed" : ""}">${text || placeholder}</span>`
    + (text ? `<span class="send ready">${icon("arrow-up", 20, 2.25)}</span>` : `<span class="send mic">${icon("mic", 21)}</span>`) + `</div>`;

  function keyboard(words) {
    const keys = (letters) => [...letters].map((c) => `<span class="key">${c}</span>`).join("");
    return `<div class="kbd"><div class="sugg">${words.map((w, i) => `<span>${i === 1 ? `<b>${w}</b>` : w}</span>`).join("")}</div>`
      + `<div class="krow">${keys("qwertyuiop")}</div><div class="krow">${keys("asdfghjkl")}</div>`
      + `<div class="krow"><span class="key fn">${icon("arrow-big-up", 20)}</span>${keys("zxcvbnm")}<span class="key fn">${icon("delete", 20)}</span></div>`
      + `<div class="krow"><span class="key fn">?123</span><span class="key sm">,</span><span class="key space">English</span><span class="key sm">.</span><span class="key enter">${icon("corner-down-left", 20)}</span></div>`
      + `<div class="navrow">${icon("chevron-down", 18)}</div></div>`;
  }

  // ---------- Home ----------
  const dayTop = (sub, plan = true) => `<div class="daytop"><div class="d"><h1>Wednesday, Dec 23</h1><p>${sub}</p></div>${plan ? `<span class="btn quiet sm">${icon("compass", 16)}Plan my day</span>` : ""}</div>`;

  const band = `<div class="card band"><div class="two">`
    + `<div><div class="kicker">Now</div><div class="ev-title">Send the invoice</div><div class="ev-sub">Top of your list · Today</div></div>`
    + `<div><div class="kicker"><span class="dot"></span>Next</div><div class="ev-title">Design review</div><div class="ev-sub">10:30 AM · in 49 min</div></div></div>`
    + `<div class="sug"><div class="kicker acc">${icon("compass", 14)}Suggested next</div><div class="ev-title">Book the flights to Lisbon</div><div class="ev-sub">Due Friday, and 3 tasks wait for it.</div><div class="acts"><span class="btn primary sm">Start</span><span class="btn quiet sm">See the full plan</span></div></div></div>`;

  function stats(due, overdue, done) {
    const bars = (values, on) => `<span class="bars">${values.map((n, i) => `<i class="${on && i === 6 ? "on" : ""}" style="height:${n ? 4 + n * 3 : 3}px"></i>`).join("")}</span>`;
    const cell = (label, n, values, cls = "") => `<div><div class="stat-label">${label}</div><span class="stat-num web ${cls}">${n}</span>${bars(values, true)}</div>`;
    return `<div class="card stats web">${cell("Due today", due, [1, 0, 2, 1, 0, 1, due])}${cell("Overdue", overdue, [0, 0, 1, 1, 0, 0, overdue], overdue ? "danger" : "")}${cell("Done this week", done, [1, 0, 3, 1, 2, 0, 1])}</div>`;
  }
  const quickAdd = `<div class="card quickadd"><span class="plus">${icon("plus", 20, 2.25)}</span><span>Add a task</span><span class="tools2" style="margin-left:auto;display:flex;color:var(--muted)"><span class="iconbtn" style="width:40px">${icon("calendar-days", 19)}</span><span class="iconbtn" style="width:40px">${icon("flag", 19)}</span></span></div>`;
  function taskRow(title, due, tone, extra, prio) {
    return `<div class="trow"><span class="check${tone === "overdue" ? " danger" : ""}"></span><div class="body"><div class="t">${title}</div><div class="s">${due ? `<span class="${tone}">${due}</span>` : ""}${extra || ""}</div></div>${prio ? `<span class="prio ${prio === "High" ? "high" : prio === "Medium" ? "med" : ""}">${prio}</span>` : ""}</div>`;
  }
  const proj = (name, color) => `<span style="display:inline-flex;align-items:center;gap:5px"><i style="width:8px;height:8px;border-radius:50%;background:${color}"></i>${name}</span>`;
  const WEB = proj("Website redesign", "#2563eb"), TRIP = proj("Trip to Lisbon", "#d97706");
  const focus = (rows) => `<div class="card"><div class="card-head"><h3>Focus</h3><a>View all</a></div>${rows}</div>`;
  const FOCUS = focus(taskRow("Send the invoice", "Today", "today", WEB, "High") + taskRow("Book the flights to Lisbon", "Fri", "soon", TRIP, "Medium") + taskRow("Reply to the landlord", "", "", "", "") + taskRow("Choose the new header", "", "", WEB, "Low"));

  const home = (who, extra = "") => topBar(who) + `<div class="page tight stack">${dayTop("1 task due today.")}${extra}${band}${stats(1, 0, 8)}${quickAdd}${FOCUS}</div>` + aiBar() + tabBar();

  /** Home as the web shows it on a phone today, with made-up data: the big greeting and the space above the first card. */
  function homeBefore() {
    return `<header class="topbar">${menuBtn}<span style="display:flex;align-items:center;gap:9px;font-size:13px;font-weight:550">${avatar("", "A").replace("avatar", "avatar").replace('class="avatar "', 'class="avatar" style="width:28px;height:28px;font-size:12px"')}Ana Ruiz</span><span class="spacer"></span>${searchBtn}</header>`
      + `<div class="page stack" style="padding-top:22px"><div><div class="date">Wednesday, December 23</div><div class="greeting">Good morning, Ana</div><div class="summary">1 task due today.</div></div>`
      + `<div style="display:flex;gap:8px"><span class="btn quiet" style="width:44px;padding:0">${icon("search", 18)}</span><span class="btn quiet">${icon("compass", 17)}Plan my day</span></div>`
      + `${band}${stats(1, 0, 8)}${quickAdd}${FOCUS}</div>` + `<div class="aibar">${spark(22)}<span class="ph-text">${ASK}</span><span class="send">${icon("arrow-up", 20, 2.25)}</span></div>` + tabBar();
  }
  const ruler = () => `<div class="ruler" data-ruler></div>`;

  const onlyHere = `<div class="card only">${icon("smartphone", 20)}<div><b>Your work is only on this phone</b><p>Sign in to see the same tasks, notes and events here and on the web.</p><div class="acts"><span class="btn primary sm">Sign in</span><span class="btn quiet sm" style="border-color:transparent;background:transparent;color:var(--muted)">Not now</span></div></div></div>`;
  function homeOut() {
    return topBar("out") + `<div class="page tight stack">${dayTop("1 task due today.")}${onlyHere}`
      + `<div class="card band"><div class="two"><div><div class="kicker">Now</div><div class="ev-title">Water the plants</div><div class="ev-sub">Top of your list · Today</div></div><div><div class="kicker">Next</div><div class="ev-title">No events today</div><div class="ev-sub"><a>Open calendar</a></div></div></div></div>`
      + stats(1, 0, 2) + quickAdd + focus(taskRow("Water the plants", "Today", "today", "", "") + taskRow("Buy light bulbs", "Fri", "soon", "", "Low")) + `</div>`
      + aiBar("", "Add a task…") + tabBar();
  }

  // ---------- The account sheet and the menu ----------
  const seg = (options, on) => `<span class="seg3">${options.map((o) => `<span class="${o === on ? "on" : ""}">${o}</span>`).join("")}</span>`;
  const looks = `<div class="arow">${icon("sun-moon", 20)}<span class="v">Theme</span>${seg(["System", "Light", "Dark"], "System")}</div>`
    + `<div class="arow">${icon("palette", 20)}<span class="v">Accent</span><span class="swatches">${["#0a6f68", "#1d5fd1", "#6d3fd1", "#96306e", "#3b4754"].map((c, i) => `<i class="${i ? "" : "on"}" style="background:${c}"></i>`).join("")}</span></div>`
    + `<div class="arow">${icon("a-large-small", 20)}<span class="v">Text size</span>${seg(["S", "M", "L", "XL"], "M")}</div>`;
  const close = `<span class="iconbtn">${icon("x", 20)}</span>`;
  const accountIn = `<div class="scrim"></div><div class="asheet"><div class="grab"></div>`
    + `<div class="who">${avatar("l")}<span class="v"><b>Ana Ruiz</b><small>ana@example.com</small></span>${close}</div>`
    + `<div class="arow ok">${icon("circle-check", 20)}<span class="v">Up to date<small>Same on this phone and on the web</small></span></div><div class="asep"></div>`
    + `<div class="arow">${icon("circle-user-round", 20)}<span class="v">Account settings</span>${icon("chevron-right", 18)}</div><div class="arow">${icon("message-square-text", 20)}<span class="v">Send feedback</span>${icon("chevron-right", 18)}</div><div class="asep"></div>${looks}<div class="asep"></div>`
    + `<div class="arow">${icon("log-out", 20)}<span class="v">Log out</span></div><div class="legal"><span>Privacy</span><span>Terms</span></div></div>`;
  const accountOut = `<div class="scrim"></div><div class="asheet"><div class="grab"></div>`
    + `<div class="who">${nobody("l")}<span class="v"><b>You’re not signed in</b><small>Your work is only on this phone</small></span>${close}</div>`
    + `<div class="say">Sign in to see the same tasks, notes, projects and events here and on the web.</div>`
    + `<div class="signbtns"><span class="big">${google}Continue with Google</span><span class="big primary">Sign in with email</span><span class="big plain">Create an account</span></div><div class="asep"></div>${looks}`
    + `<div class="legal"><span>Privacy</span><span>Terms</span></div></div>`;

  function menu(who) {
    const item = (name, ic, end = "", on = false) => `<div class="nav-item${on ? " on" : ""}">${icon(ic, 20)}${name}${end}</div>`;
    const n = (count) => `<span class="n">${count}</span>`;
    const project = (name, color, count) => `<div class="nav-item"><i class="pdot" style="background:${color}"></i>${name}<span class="n">${count}</span><span class="chev">${icon("chevron-right", 16)}</span></div>`;
    const signedIn = who === "in";
    return `<div class="scrim"></div><aside class="drawer"><div class="dhead">${brand}<span class="spacer"></span>${close}</div>`
      + `<div class="newtask"><span class="btn primary">${icon("plus", 18, 2.25)}New task</span><span class="tile">${spark(22)}</span></div>`
      + item("Home", "house", "", true) + item("Chats", "messages-square", signedIn ? `<span class="badge">3</span>` : "") + item("Tasks", "square-check-big", n(signedIn ? 22 : 2))
      + `<div class="nav-label">Work</div>` + item("Calendar", "calendar-days") + item("Notes", "notebook-pen") + item("My day", "sun") + item("Boards", "square-kanban")
      + `<div class="nav-label"><span>Projects</span>${icon("plus", 16)}</div>`
      + (signedIn ? project("Website redesign", "#2563eb", 8) + project("Trip to Lisbon", "#d97706", 5) : project("Home", "#15803d", 2))
      + `<div class="nav-label">Tools</div>` + item("Planner", "compass") + item("Goals", "target") + item("Roadmap", "map")
      + (signedIn
        ? `<div class="accbar">${avatar()}<span class="v"><b>Ana Ruiz</b><small>Settings and theme</small></span><span class="iconbtn belldot">${icon("bell", 20)}</span></div>`
        : `<div class="accbar">${nobody()}<span class="v"><b>Not signed in</b><small>Only on this phone</small></span><span class="pill">Sign in</span></div>`)
      + `</aside>`;
  }

  // ---------- Listening and voice notes ----------
  const wave = (n = 14) => `<span class="wave">${Array.from({ length: n }, (_, i) => `<i style="height:${6 + Math.round(18 * Math.abs(Math.sin(i * 1.3 + 0.6)))}px"></i>`).join("")}</span>`;
  const listening = `<div class="scrim" style="opacity:.55"></div><div class="listen"><div class="top">${icon("mic", 18)}Listening${wave()}</div>`
    + `<div class="words">Create a task to paint the fence on Saturday <span>and add it to…</span></div>`
    + `<div class="acts"><span class="btn quiet">Cancel</span><span class="btn quiet">${icon("audio-lines", 17)}Voice note</span><span class="spacer2"></span><span class="send stop" title="Stop">${icon("square", 17, 2.5).replace('fill="none"', 'fill="currentColor"')}</span></div></div>`;
  const listeningBar = `<div class="listen" style="bottom:88px"><div class="top">${icon("mic", 18)}Listening${wave()}</div><div class="words" style="padding:6px 0 10px">What’s on my calendar <span>this week</span></div><div class="acts"><span class="btn quiet">Cancel</span><span class="btn quiet">${icon("audio-lines", 17)}Voice note</span><span class="spacer2"></span><span class="send stop">${icon("square", 17, 2.5).replace('fill="none"', 'fill="currentColor"')}</span></div></div>`;
  const recording = `<header class="notebar"><span class="iconbtn ink">${icon("arrow-left", 22)}</span><span style="font-weight:600;font-size:16px">Voice note</span></header><div class="recpage"><div class="st"><i></i>Recording</div><div class="time">0:24</div>`
    + `<div style="margin-top:14px">${wave(34)}</div><div class="tx">Ask Leo about the apartment near the river, and book the tram tour before Friday. <span>The museum is closed on…</span></div></div>`
    + `<div class="recbtns"><div><span class="round" style="margin:auto">${icon("trash-2", 22)}</span><div class="rl">Discard</div></div><div><span class="round main" style="margin:auto">${icon("square", 26, 2.5).replace('fill="none"', 'fill="currentColor"')}</span><div class="rl">Stop and save</div></div><div><span class="round" style="margin:auto">${icon("pause", 22)}</span><div class="rl">Pause</div></div></div>`;

  // ---------- Notes ----------
  /** A recording's player: play, the place in it, the speed and what else can be done with it. */
  const player = ({ at = "0:12", part = 34, of = "0:36", playing = false, speed = "1×", name = "" } = {}) => `<div class="card player"><span class="pbtn">${icon(playing ? "pause" : "play", 19, 2.25).replace('fill="none"', 'fill="currentColor"')}</span>`
    + `<div class="mid">${name ? `<div class="nm">${name}</div>` : ""}<div class="track"><i style="width:${part}%"></i><b style="left:${part}%"></b></div><div class="tms"><span>${at}</span><span>${of}</span></div></div><span class="spd">${speed}</span><span class="iconbtn">${icon("ellipsis", 20)}</span></div>`;
  const noteBar = (state = "Saved") => `<header class="notebar"><span class="iconbtn ink">${icon("arrow-left", 22)}</span><span class="spacer"></span>${state ? `<span class="saved">${icon("check", 15, 2.5)}${state}</span>` : ""}<span class="iconbtn ink">${icon("share-2", 20)}</span><span class="iconbtn ink">${icon("ellipsis", 21)}</span></header>`;
  const noteTools = (bottom) => `<div class="tools" style="bottom:${bottom}px"><span class="iconbtn">${icon("square-check-big", 20)}</span><span class="iconbtn">${icon("paperclip", 20)}</span><span class="iconbtn">${icon("link", 20)}</span><span class="iconbtn">${icon("mic", 21)}</span><span class="rec">${icon("audio-lines", 18)}Voice note</span></div>`;
  const TRIPCHIP = `<span class="nchip on"><i style="background:#d97706"></i>Trip to Lisbon${icon("chevron-down", 14)}</span>`;
  const noteNew = noteBar("") + `<div class="editor" style="padding-top:8px"><div class="nh empty">Title</div><div class="nmeta"><span class="nchip">${icon("folder", 15)}Project</span></div><div class="ntext empty">Start writing<span class="caret"></span></div></div>` + noteTools(296) + keyboard(["The", "I", "We"]);
  const noteBody = `<p>Ask Leo about the apartment near the river, and book the tram tour before Friday.</p><p>The museum is closed on Mondays, so we go on Tuesday morning.</p>`;
  const notePage = noteBar() + `<div class="editor" style="padding-top:8px"><div class="nh">Ideas for the trip</div><div class="nmeta">${TRIPCHIP}<span class="nchip">${icon("calendar-days", 15)}Tram tour, Fri</span></div>`
    + player()
    + `<div class="ntext">${noteBody}</div><div class="card linked"><div class="card-head"><h3>Tasks from this note</h3></div>${taskRow("Book the tram tour", "Fri", "soon", TRIP, "")}</div></div>` + noteTools(26);
  const notesList = topBar() + `<div class="ph"><h1>Notes</h1><span class="btn quiet sm">${icon("plus", 16, 2.25)}Note</span></div><div class="notes" style="padding-top:10px"><div class="card quickadd"><span class="plus">${icon("plus", 20, 2.25)}</span><span>Name a new note</span></div>`
    + [["Ideas for the trip", "Ask Leo about the apartment near the river, and book the tram tour before Friday.", "Edited just now", "0:36", "audio-lines"], ["Launch checklist", "Copy, pictures, the price page and the redirect from the old address.", "Edited today", "2 files", "paperclip"], ["Books to read", "Three for the holidays.", "Edited Monday", "", ""]].map(([t, x, m, chip, ic]) => `<div class="card note"><div class="t">${t}</div><div class="x">${x}</div><div class="m">${m}${chip ? `<span class="chip">${icon(ic, 13)}${chip}</span>` : ""}</div></div>`).join("") + `</div>` + aiBar() + tabBar("none");
  /** Right after Stop: the sound is safe, and its words are still being written. */
  const noteSaving = noteBar() + `<div class="editor" style="padding-top:8px"><div class="nh empty">Title</div><div class="nmeta"><span class="nchip">${icon("folder", 15)}Project</span></div>${player({ at: "0:00", part: 0 })}`
    + `<div class="writing"><span class="ring"></span>Writing the words…</div>${[96, 88, 93, 41].map((w) => `<div class="sk" style="width:${w}%"></div>`).join("")}</div>` + noteTools(26);
  /** A browser that can't listen and record at once: the words come after Stop. */
  const recordingLater = recording.replace(/<div class="tx">.*?<\/div>/, `<div class="tx" style="text-align:center;font-size:16px;line-height:24px;color:var(--muted)">The words are written when you stop.</div>`);
  const piece = (body, theme = "light", height = 322) => `<div class="crop piece ${theme}" style="height:${height}px">${body}</div>`;
  const playerMenu = player({ at: "0:21", part: 58, playing: true, speed: "1.5×" }) + `<div class="pop"><div>${icon("share-2", 19)}Share the sound</div><div>${icon("download", 19)}Save the sound</div><div class="danger">${icon("trash-2", 19)}<span>Delete the sound<small>The words stay in the note</small></span></div></div>`;
  /** The first voice note in a phone's browser: the free speech model comes once, and only if the person wants it. */
  const askWords = player({ at: "0:00", part: 0 }) + `<div class="card ask"><b>Write the words on this phone?</b><p>One free download of about 85 MB. After that it works without a connection, and your voice stays on the phone.</p><div class="askbtns"><span class="btn primary">Download now</span><span class="btn quiet">Wait for Wi-Fi</span></div><span class="notnow">Not now</span></div>`;
  /** A device that can't do both: the person chooses which one before recording. */
  const either = `<div class="either"><div class="seg2"><span class="on">${icon("audio-lines", 18)}Sound</span><span>${icon("align-left", 18)}Words</span></div><p>Play it again any time.<br>The words aren’t written.</p><span class="round main">${icon("mic", 30)}</span><div class="rl">Record</div></div>`;
  const twoRecordings = player({ name: "Recording 1 · 9:41 AM" }) + player({ name: "Recording 2 · 3:15 PM", at: "0:00", part: 0, of: "0:12" }).replace('class="card player"', 'class="card player" style="margin-top:8px"') + `<div class="ntext" style="margin-top:12px;line-height:25px"><p>…so we go on Tuesday morning.</p><p>Recording 2, 3:15 PM<br>Leo says the apartment is free from Friday.</p></div>`;
  const inList = `<div class="card note"><div class="t">Ideas for the trip</div><div class="x">Ask Leo about the apartment near the river, and book the tram tour before Friday.</div><div class="m">Edited just now<span class="chip">${icon("audio-lines", 13)}0:36</span></div></div><div class="card note" style="margin-top:10px"><div class="t">Voice note</div><div class="x">Writing the words…</div><div class="m">Edited just now<span class="chip">${icon("audio-lines", 13)}1:04</span></div></div>`;

  // ---------- Signing in ----------
  const welcome = `<div class="welcome">${brand}<h1>One workspace, on your phone and on the web</h1><div class="lead">Sign in once. What you change in one place shows in the other.</div>`
    + `<div class="benefits"><div>${icon("monitor-smartphone", 21)}Your tasks, notes, projects and events, the same everywhere</div><div>${icon("sparkles", 21)}The AI assistant, by typing or by voice</div><div>${icon("messages-square", 21)}Chats with the people in your projects</div></div>`
    + `<div class="bottom"><span class="big">${google}Continue with Google</span><span class="big primary">Sign in with email</span><span class="big">Create an account</span><span class="big plain" style="color:var(--muted)">Use it without an account</span></div></div>`;
  const signSheet = homeOut() + accountOut;
  const bring = home("in") + `<div class="scrim"></div><div class="asheet"><div class="grab"></div><div class="who">${avatar("l")}<span class="v"><b>Welcome, Ana</b><small>ana@example.com</small></span></div>`
    + `<div class="say">This phone has work that isn’t in your account yet:</div><div class="what"><div>${icon("square-check-big", 19)}Tasks<b>2</b></div><div>${icon("notebook-pen", 19)}Notes<b>4</b></div><div>${icon("calendar-days", 19)}Events<b>1</b></div></div>`
    + `<div class="signbtns"><span class="big primary">Add it to my account</span><span class="big">Leave it out</span></div><div class="say m" style="font-size:13.5px;line-height:19px;padding-bottom:6px">Left out, it stays safe on this phone, apart from your account. You can add it later in Settings.</div></div>`;
  const synced = home("in") + `<div class="toast">${icon("circle-check", 19)}Added 7 items. This phone and the web now match.</div>`;

  // ---------- The sheets ----------
  const cell = (label, note, body) => `<div><div class="cell-label">${label}${note ? ` <span>${note}</span>` : ""}</div>${body}</div>`;
  const row = (cells) => `<div class="row">${cells.join("")}</div>`;
  const sheet = (kicker, title, desc, rows) => `<div class="sheet"><div class="sheet-head"><div class="sheet-kicker">${kicker}</div><div class="sheet-title">${title}</div><div class="sheet-desc">${desc}</div></div><div class="rows">${rows.join("")}</div></div>`;
  const KICK = "AI Multi on a phone · the same on the web and on Android";
  const option = (letter, name, why, best) => `<div class="opt"><b>${letter}. ${name}</b>${best ? "<em>Recommended</em>" : ""}<span>${why}</span></div>`;
  const under = `<div class="page tight">${dayTop("1 task due today.")}</div>`;
  const four = (design) => row([
    cell("Signed in", "", cropTop(topBar("in", design) + under, "light", 156)),
    cell("Not signed in", "on the app", cropTop(topBar("out", design) + under, "light", 156)),
    cell("Guest", "on the web", cropTop(topBar("guest", design) + under, "light", 156)),
    cell("Dark", "", cropTop(topBar("in", design) + under, "dark", 156)),
  ]);

  const SHEETS = {
    header: () => sheet(KICK, "The top bar: logo, name and who is signed in", "Your picture on the right, where Gmail, Drive and Keep have it. Not signed in, a Sign in button takes its place. The bar is the same on every page.", [
      four("a"),
      row([
        cell("Narrow phone", "360 px, signed in", cropTop(topBar("in") + under, "light", 156, 360)),
        cell("Narrow phone", "360 px, not signed in", cropTop(topBar("out") + under, "light", 156, 360)),
        cell("Narrow phone", "360 px, a guest on the web", cropTop(topBar("guest") + under, "light", 156, 360)),
        cell("Not signed in", "dark", cropTop(topBar("out") + under, "dark", 156)),
      ]),
    ]),
    account: () => sheet(KICK, "Your account, one tap away", "A tap on your picture, or on Sign in, opens the sheet. The menu is the web’s, with the account at the bottom.", [row([
      cell("Account", "signed in", phone(home("in") + accountIn)),
      cell("Account", "not signed in", phone(homeOut() + accountOut)),
      cell("Menu", "signed in", phone(home("in") + menu("in"))),
      cell("Menu", "not signed in, dark", phone(homeOut() + menu("out"), "dark")),
    ])]),
    ai: () => sheet(KICK, "The AI bar: a microphone when it’s empty, an arrow when you type", "The microphone leaves the top bar. It’s now on every page that has the AI bar, and inside the AI’s chat.", [
      row([
        cell("Empty", "the microphone", cropBottom(aiBar() + tabBar())),
        cell("Typing", "the arrow", cropBottom(aiBar("Paint the fence on Saturday") + tabBar())),
        cell("Not signed in", "", cropBottom(aiBar("", "Add a task…") + tabBar())),
        cell("Typing", "dark", cropBottom(aiBar("Paint the fence on Saturday") + tabBar(), "dark")),
      ]),
      row([
        cell("Listening", "your words show as you say them", phone(home("in") + listening)),
        cell("Voice note", "keeps the sound and its words", phone(recording)),
        cell("The saved voice note", "the sound, and its words under it", phone(notePage)),
        cell("Listening", "dark", phone(home("in") + listening, "dark")),
      ]),
    ]),
    home: () => sheet(KICK, "Home starts with your day, not with a greeting", `The greeting is gone. The date, what’s due and Plan my day share one row, so the first card starts <b data-saved></b> px higher.`, [row([
      cell("Today", "on the web", phone(homeBefore() + ruler())),
      cell("New", "signed in", phone(home("in") + ruler())),
      cell("New", "not signed in", phone(homeOut())),
      cell("New", "dark", phone(home("in"), "dark")),
    ])]),
    note: () => sheet(KICK, "A note is a page, not a pop-up", "The whole screen is for writing. The tools sit above the keyboard: make a task, attach, link, dictate and voice note.", [row([
      cell("Notes", "a tap opens the page", phone(notesList)),
      cell("New note", "", phone(noteNew)),
      cell("A note", "with its recording and tasks", phone(notePage)),
      cell("A note", "dark", phone(notePage, "dark")),
    ])]),
    voice: () => sheet(KICK, "A voice note: the sound on top, its words under it", "The sound is saved first. Its words are the note’s text: correct them, search them, make tasks from them. Both are free, with no daily limit.", [
      row([
        cell("1. Recording", "the words show as you speak", phone(recording)),
        cell("1. Recording", "in a phone’s browser", phone(recordingLater)),
        cell("2. Just saved", "the sound first, then the words", phone(noteSaving)),
        cell("3. The voice note", "play it, read it, correct it", phone(notePage)),
        cell("3. The voice note", "dark", phone(notePage, "dark")),
      ]),
      row([
        cell("The player", "its speed, and what else it can do", piece(playerMenu)),
        cell("The first time", "in a phone’s browser", piece(askWords)),
        cell("A switch", "where a device can’t do both", piece(either)),
        cell("Two recordings", "in one note", piece(twoRecordings)),
        cell("In the list of notes", "with its length", piece(inList)),
      ]),
    ]),
    signin: () => sheet(KICK, "Signing in brings you to the same workspace", "The app works without an account and always says so. After signing in, it shows the web’s workspace at once and asks one question about what was only on the phone.", [row([
      cell("1. First start", "", phone(welcome)),
      cell("2. Without an account", "every page says so", phone(homeOut())),
      cell("3. Sign in", "from any page", phone(signSheet)),
      cell("4. One question", "only if there’s something", phone(bring)),
      cell("5. One workspace", "", phone(synced)),
    ])]),
  };
  const wanted = new URLSearchParams(location.search).get("sheet");
  document.body.innerHTML = wanted ? SHEETS[wanted]() : Object.values(SHEETS).map((draw) => draw()).join("");
  const drawn = document.querySelector(".sheet").getBoundingClientRect();
  document.title = `${Math.ceil(drawn.width)}x${Math.ceil(drawn.height)}`;
  const starts = [...document.querySelectorAll("[data-ruler]")].map((line) => {
    const screen = line.closest(".phone"), top = screen.getBoundingClientRect().top;
    const card = screen.querySelector(".band").getBoundingClientRect().top - top, bar = screen.querySelector(".topbar").getBoundingClientRect().top - top;
    line.style.top = `${card - 8}px`;
    screen.previousElementSibling.insertAdjacentHTML("beforeend", ` <span>· ${Math.round(card - bar)} px before the first card</span>`);
    return card - bar;
  });
  const saved = document.querySelector("[data-saved]");
  if (saved) saved.textContent = Math.round(starts[0] - starts[1]);
})();
