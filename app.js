(() => {
  "use strict";

  const APP_VERSION = "v1.2";

  // ---------- 저장소 ----------
  const KEY = "haru-econ-entries-v1";
  const DRAFT = "haru-econ-draft-";
  const safe = {
    get(k, fb) { try { const v = localStorage.getItem(k); return v ? JSON.parse(v) : fb; } catch { return fb; } },
    set(k, v) { try { localStorage.setItem(k, JSON.stringify(v)); return true; } catch { return false; } },
    del(k) { try { localStorage.removeItem(k); } catch {} },
  };
  let entries = safe.get(KEY, {});
  const persist = () => {
    if (!safe.set(KEY, entries)) toast("저장 공간에 문제가 있어요. 백업을 내보내 주세요.");
  };

  const CATEGORIES = ["금리·통화", "환율·외환", "주식·증시", "부동산", "물가", "고용·노동", "무역·수출", "산업·기업", "정부·재정", "글로벌", "가상자산", "기타"];

  const FIELDS = [
    { k: "summary", label: "한 줄 요약", hint: "이 뉴스를 친구에게 한 문장으로 말한다면?", rows: 2 },
    { k: "what", label: "무슨 일이 일어났나 (팩트)", hint: "누가, 언제, 무엇을, 얼마나? 숫자는 꼭 적어두기", rows: 4 },
    { k: "why", label: "왜 일어났나 (원인·배경)", hint: "이 일이 생긴 이유는? 이전에 어떤 흐름이 있었나?", rows: 4 },
    { k: "impact", label: "누구에게 어떤 영향이 있나", hint: "가계 / 기업 / 정부 / 금융시장(주식·채권·환율) 각각 생각해보기", rows: 5 },
    { k: "terms", label: "관련 경제 용어", hint: "쉼표로 구분 (예: 기준금리, 장단기 금리차)", rows: 1, input: true },
    { k: "opinion", label: "내 생각과 전망", hint: "앞으로 어떻게 될까? 나라면 어떻게 대응할까?", rows: 4 },
    { k: "watch", label: "앞으로 지켜볼 것", hint: "다음 발표 일정, 확인할 지표 등", rows: 2 },
  ];

  const SOURCES = [
    ["네이버 경제", "news.naver.com", "https://news.naver.com/section/101"],
    ["한국경제", "hankyung.com", "https://www.hankyung.com/economy"],
    ["매일경제", "mk.co.kr", "https://www.mk.co.kr/news/economy/"],
    ["연합뉴스 경제", "yna.co.kr", "https://www.yna.co.kr/economy/all"],
    ["조선비즈", "biz.chosun.com", "https://biz.chosun.com/"],
    ["한국은행", "보도자료", "https://www.bok.or.kr/portal/bbs/B0000501/list.do?menuNo=201264"],
    ["Reuters", "Business", "https://www.reuters.com/business/"],
    ["Bloomberg", "Markets", "https://www.bloomberg.com/markets"],
  ];

  // ---------- 날짜 ----------
  const pad = (n) => String(n).padStart(2, "0");
  const ymd = (d) => `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
  const parse = (s) => { const [y, m, d] = s.split("-").map(Number); return new Date(y, m - 1, d); };
  const addDays = (s, n) => { const d = parse(s); d.setDate(d.getDate() + n); return ymd(d); };
  const today = () => ymd(new Date());
  const WD = ["일", "월", "화", "수", "목", "금", "토"];
  const fmt = (s, withYear = false) => {
    const d = parse(s);
    return `${withYear ? d.getFullYear() + "년 " : ""}${d.getMonth() + 1}월 ${d.getDate()}일 (${WD[d.getDay()]})`;
  };
  const daysBetween = (a, b) => Math.round((parse(b) - parse(a)) / 86400000);

  // ---------- 유틸 ----------
  const esc = (s) => String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => [...root.querySelectorAll(sel)];
  const view = $("#view");
  let toastTimer;
  function toast(msg) {
    const t = $("#toast");
    t.textContent = msg;
    t.classList.add("show");
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => t.classList.remove("show"), 2200);
  }
  const sortedDates = () => Object.keys(entries).sort().reverse();
  const splitTerms = (s) => String(s || "").split(/[,，、\n]/).map((t) => t.trim()).filter(Boolean);
  const safeUrl = (u) => /^https?:\/\//i.test(u || "") ? u : "";

  function streaks() {
    const set = new Set(Object.keys(entries));
    let cur = 0;
    let d = set.has(today()) ? today() : addDays(today(), -1);
    while (set.has(d)) { cur++; d = addDays(d, -1); }
    let best = 0, run = 0, prev = null;
    for (const s of [...set].sort()) {
      run = prev && daysBetween(prev, s) === 1 ? run + 1 : 1;
      best = Math.max(best, run);
      prev = s;
    }
    return { cur, best, total: set.size };
  }

  function termOfDay(dateStr) {
    const list = window.ECON_TERMS || [];
    const idx = Math.floor(parse(dateStr).getTime() / 86400000) % list.length;
    return list[(idx + list.length) % list.length];
  }

  async function copy(text) {
    try { await navigator.clipboard.writeText(text); return true; }
    catch {
      const ta = document.createElement("textarea");
      ta.value = text; document.body.appendChild(ta); ta.select();
      let ok = false; try { ok = document.execCommand("copy"); } catch {}
      ta.remove(); return ok;
    }
  }

  function buildPrompt(e) {
    const mine = FIELDS.filter((f) => f.k !== "summary" && e[f.k]).map((f) => `- ${f.label}: ${e[f.k]}`).join("\n");
    return [
      "다음 경제 뉴스를 경제 공부하는 사람이 이해하기 쉽게 분석해줘.",
      "",
      `제목: ${e.title || "(제목 없음)"}`,
      e.url ? `링크: ${e.url}` : "",
      e.summary ? `요약: ${e.summary}` : "",
      "",
      "1) 핵심 내용 3줄 요약",
      "2) 배경과 원인",
      "3) 가계·기업·정부·금융시장(주식/채권/환율)별 영향",
      "4) 꼭 알아야 할 경제 용어 설명",
      "5) 앞으로 지켜봐야 할 지표나 일정",
      mine ? "\n아래는 내가 직접 해본 분석이야. 틀린 부분이나 놓친 관점을 피드백해줘.\n" + mine : "",
    ].filter((l) => l !== "").join("\n").replace(/\n{3,}/g, "\n\n");
  }

  function entryText(e) {
    const lines = [`[하루경제] ${fmt(e.date, true)}`, `📰 ${e.title}`];
    if (e.url) lines.push(e.url);
    FIELDS.forEach((f) => { if (e[f.k]) lines.push(`\n■ ${f.label}\n${e[f.k]}`); });
    if (e.followup) lines.push(`\n■ 회고\n${e.followup}`);
    return lines.join("\n");
  }

  // ---------- 랜덤 기사 (news.json은 GitHub Actions가 하루 3번 수집) ----------
  const PICK = "haru-econ-pick";
  let newsCache = null;
  async function loadNews() {
    if (newsCache) return newsCache;
    try {
      const r = await fetch("news.json", { cache: "no-cache" });
      if (!r.ok) throw new Error(r.status);
      const d = await r.json();
      newsCache = { updatedAt: d.updatedAt || "", items: (d.items || []).filter((i) => i && i.title && safeUrl(i.url)) };
    } catch { newsCache = { updatedAt: "", items: [] }; }
    return newsCache;
  }
  function pickNews(items, mode) {
    const prev = safe.get(PICK, null);
    if (mode && typeof mode === "object") { safe.set(PICK, { date: today(), url: mode.url }); return mode; }
    if (!mode && prev && prev.date === today()) {
      const kept = items.find((i) => i.url === prev.url);
      if (kept) return kept;
    }
    const used = new Set(Object.values(entries).map((e) => e.url));
    let pool = items.filter((i) => !used.has(i.url) && (!prev || i.url !== prev.url));
    if (!pool.length) pool = items;
    const it = pool[Math.floor(Math.random() * pool.length)];
    safe.set(PICK, { date: today(), url: it.url });
    return it;
  }
  const CAT_RULES = [
    ["가상자산", /비트코인|가상자산|코인|암호화폐|스테이블/],
    ["금리·통화", /금리|한은|한국은행|금통위|통화정책|연준|Fed|FOMC|국채/],
    ["환율·외환", /환율|원화|달러|엔화|외환|위안/],
    ["부동산", /부동산|아파트|집값|전세|월세|분양|주택|재건축|청약/],
    ["물가", /물가|CPI|인플레|가격 인상|장바구니/],
    ["고용·노동", /고용|실업|일자리|취업|임금|노조|최저임금|채용/],
    ["무역·수출", /수출|수입|무역|관세|통상|FTA/],
    ["주식·증시", /코스피|코스닥|증시|주가|상장|공모|ETF|외국인 순매|나스닥|S&P/],
    ["정부·재정", /예산|세수|재정|세금|국세|추경|기재부|기획재정부|정부/],
    ["글로벌", /미국|중국|일본|유럽|트럼프|글로벌|세계/],
  ];
  const guessCategory = (t) => (CAT_RULES.find(([, re]) => re.test(t)) || ["산업·기업"])[0];
  function timeAgo(iso) {
    if (!iso) return "";
    const m = Math.round((Date.now() - new Date(iso).getTime()) / 60000);
    if (isNaN(m)) return "";
    if (m < 60) return `${Math.max(1, m)}분 전`;
    if (m < 60 * 24) return `${Math.floor(m / 60)}시간 전`;
    return `${Math.floor(m / 1440)}일 전`;
  }

  async function fillNewsCard(mode) {
    const box = $("#newsCard");
    if (!box) return;
    const { updatedAt, items } = await loadNews();
    if (!$("#newsCard")) return; // 그 사이 화면이 바뀐 경우
    if (!items.length) {
      box.innerHTML = `<h2>🎲 랜덤 경제 기사</h2><p class="small muted" style="margin:0">아직 기사 목록이 없어요. 매일 오전 6시 · 낮 12시 · 오후 6시에 자동으로 모아요. 그동안은 아래 ‘뉴스 찾으러 가기’를 이용해주세요.</p>`;
      return;
    }
    const it = pickNews(items, mode);
    const done = !!entries[today()];
    box.innerHTML = `
      <h2>🎲 ${done ? "더 읽어볼 기사" : "오늘의 랜덤 기사"}</h2>
      <div class="small muted">${esc(it.source)}${it.published ? " · " + timeAgo(it.published) : ""}</div>
      <a href="${esc(it.url)}" target="_blank" rel="noopener" style="display:block;color:inherit;text-decoration:none;margin:4px 0 6px">
        <b style="font-size:16.5px;line-height:1.45">${esc(it.title)}</b>
      </a>
      ${it.summary ? `<p class="small muted" style="margin:0 0 10px">${esc(it.summary)}</p>` : ""}
      <div class="row">
        <button class="btn" id="reroll">🎲 다른 기사</button>
        <a class="btn" href="${esc(it.url)}" target="_blank" rel="noopener">기사 읽기 ↗</a>
      </div>
      ${done ? "" : `<button class="btn primary block" id="useNews" style="margin-top:8px">이 기사로 분석하기</button>`}
      <details class="guide" style="margin-top:12px">
        <summary class="small">모은 기사 ${items.length}개 전체 보기</summary>
        <div id="allNews" style="margin-top:8px">
          ${items.map((n, i) => `<div class="term" style="display:flex;gap:10px;align-items:center">
            <a href="${esc(n.url)}" target="_blank" rel="noopener" style="flex:1;color:inherit;text-decoration:none">
              <span class="small muted">${esc(n.source)}${n.published ? " · " + timeAgo(n.published) : ""}</span><br>${esc(n.title)}</a>
            <button class="chip" data-i="${i}">선택</button></div>`).join("")}
        </div>
      </details>
      ${updatedAt ? `<p class="small muted" style="margin:10px 0 0">${esc(updatedAt.slice(5, 10).replace("-", "/"))} ${esc(updatedAt.slice(11, 16))} 수집</p>` : ""}
    `;
    $("#reroll").onclick = () => fillNewsCard("reroll");
    $("#allNews").onclick = (ev) => {
      const b = ev.target.closest("[data-i]"); if (!b) return;
      fillNewsCard(items[Number(b.dataset.i)]);
      $("#newsCard").scrollIntoView({ behavior: "smooth", block: "start" });
    };
    const use = $("#useNews");
    if (use) use.onclick = () => {
      const t = today();
      const draft = safe.get(DRAFT + t, {}) || {};
      safe.set(DRAFT + t, Object.assign({}, draft, {
        title: it.title, url: it.url, source: it.source, category: guessCategory(it.title + " " + (it.summary || "")),
      }));
      location.hash = `#edit/${t}`;
    };
  }

  // ---------- 화면: 오늘 ----------
  function weekStrip() {
    const t = today();
    let html = '<div class="week">';
    for (let i = 6; i >= 0; i--) {
      const d = addDays(t, -i);
      const dt = parse(d);
      const done = !!entries[d];
      html += `<a href="#${done ? "entry" : "edit"}/${d}" style="text-decoration:none">
        <div class="d">${WD[dt.getDay()]}</div>
        <div class="dot ${done ? "done" : ""} ${d === t ? "today" : ""}">${dt.getDate()}</div></a>`;
    }
    return html + "</div>";
  }

  function renderToday() {
    const t = today();
    const e = entries[t];
    const s = streaks();
    const [term, desc] = termOfDay(t);
    const review = [7, 30, 90].map((n) => ({ n, d: addDays(t, -n) })).filter((x) => entries[x.d] && !entries[x.d].followup);

    view.innerHTML = `
      <h1>${fmt(t)}</h1>
      <p class="sub">${e ? "오늘의 분석을 완료했어요. 잘했어요!" : "오늘 읽은 경제 뉴스 하나를 골라 분석해봐요."}</p>

      <div class="streak">
        <div class="stat"><div class="num">${s.cur}</div><div class="lbl">연속 일수</div></div>
        <div class="stat"><div class="num">${s.best}</div><div class="lbl">최장 연속</div></div>
        <div class="stat"><div class="num">${s.total}</div><div class="lbl">누적 분석</div></div>
      </div>

      <div class="card">${weekStrip()}</div>

      ${e ? `
        <a class="card" href="#entry/${t}" style="display:block;text-decoration:none;color:inherit">
          <span class="tag">${esc(e.category || "기타")}</span>
          <h2 style="margin:8px 0 4px">${esc(e.title)}</h2>
          <div class="muted small">${esc(e.summary || "")}</div>
        </a>
        <div class="row" style="margin-bottom:14px">
          <a class="btn" href="#edit/${t}">수정하기</a>
          <button class="btn" id="aiBtn">AI 분석 프롬프트 복사</button>
        </div>
      ` : ""}

      <div class="card" id="newsCard"><h2>🎲 오늘의 랜덤 기사</h2><p class="small muted" style="margin:0">기사를 불러오는 중…</p></div>

      ${e ? "" : `<a class="btn block" href="#edit/${t}" style="margin-bottom:14px">✍️ 직접 고른 뉴스로 분석하기</a>`}

      ${review.length ? `
        <div class="card soft">
          <h2>📌 복습할 시간이에요</h2>
          <p class="small" style="margin:0 0 8px">예전에 했던 분석이 실제로 어떻게 됐는지 회고를 남겨보세요.</p>
          ${review.map((r) => `<a href="#entry/${r.d}" style="display:block;padding:6px 0;font-weight:600">${r.n}일 전 · ${esc(entries[r.d].title)}</a>`).join("")}
        </div>` : ""}

      <div class="card">
        <h2>📖 오늘의 경제 용어</h2>
        <b>${esc(term)}</b>
        <p style="margin:4px 0 0" class="muted">${esc(desc)}</p>
      </div>

      <div class="card">
        <h2>🔎 뉴스 찾으러 가기</h2>
        <div class="sources">
          ${SOURCES.map(([n, d, u]) => `<a href="${u}" target="_blank" rel="noopener">${n}<small>${d}</small></a>`).join("")}
        </div>
      </div>

      <div class="card">
        <details class="guide">
          <summary>💡 좋은 뉴스 고르는 법</summary>
          <ul class="small" style="margin:10px 0 0;padding-left:18px">
            <li>여러 신문 1면·경제면에 공통으로 나온 뉴스를 고르세요.</li>
            <li>숫자(금리, 환율, 성장률, 물가)가 들어간 기사가 분석하기 좋아요.</li>
            <li>“왜?”라는 질문이 떠오르는 뉴스가 공부가 많이 돼요.</li>
            <li>한 분야만 보지 말고 카테고리를 골고루 돌아가며 골라보세요.</li>
          </ul>
        </details>
      </div>
      <p class="small muted" style="text-align:center;margin:4px 0 0">하루경제 ${APP_VERSION}</p>
    `;
    fillNewsCard();
    const ai = $("#aiBtn");
    if (ai) ai.onclick = async () => toast((await copy(buildPrompt(e))) ? "복사했어요. Claude나 ChatGPT에 붙여넣으세요." : "복사에 실패했어요.");
  }

  // ---------- 화면: 작성/수정 ----------
  function renderEdit(date) {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) date = today();
    const existing = entries[date];
    const draft = safe.get(DRAFT + date, null);
    const e = Object.assign({ date, title: "", url: "", source: "", category: "", importance: 3 }, existing || {}, draft || {});

    view.innerHTML = `
      <h1>${existing ? "분석 수정" : "뉴스 분석하기"}</h1>
      <p class="sub">${draft ? "작성 중이던 내용을 불러왔어요." : "빈칸을 다 채우지 않아도 괜찮아요. 꾸준함이 핵심!"}</p>
      <form id="f" autocomplete="off">
        <div class="card">
          <label class="f" for="date" style="margin-top:0">날짜</label>
          <input type="date" id="date" name="date" value="${date}" max="${today()}">

          <label class="f" for="title">뉴스 제목 *</label>
          <input type="text" id="title" name="title" required value="${esc(e.title)}" placeholder="예: 한은, 기준금리 0.25%p 인하">

          <label class="f" for="url">기사 링크</label>
          <input type="url" id="url" name="url" value="${esc(e.url)}" placeholder="https://" inputmode="url">

          <label class="f" for="source">언론사</label>
          <input type="text" id="source" name="source" value="${esc(e.source)}" placeholder="예: 한국경제">

          <label class="f">분야</label>
          <div class="chips" id="cats">
            ${CATEGORIES.map((c) => `<button type="button" class="chip" aria-pressed="${e.category === c}" data-c="${c}">${c}</button>`).join("")}
          </div>

          <label class="f">중요도</label>
          <div class="stars" id="stars">
            ${[1, 2, 3, 4, 5].map((n) => `<button type="button" data-n="${n}" aria-label="${n}점" class="${n <= e.importance ? "on" : ""}">★</button>`).join("")}
          </div>
        </div>

        <div class="card">
          ${FIELDS.map((f) => `
            <label class="f" for="${f.k}">${f.label}<span class="hint">${f.hint}</span></label>
            ${f.input
              ? `<input type="text" id="${f.k}" name="${f.k}" value="${esc(e[f.k])}">`
              : `<textarea id="${f.k}" name="${f.k}" rows="${f.rows}">${esc(e[f.k])}</textarea>`}
          `).join("")}
        </div>

        <div class="actions row">
          <button type="button" class="btn" id="aiBtn">AI 프롬프트 복사</button>
          <button type="submit" class="btn primary">저장</button>
        </div>
      </form>
    `;

    const form = $("#f");
    let cat = e.category, imp = e.importance;
    $("#cats").onclick = (ev) => {
      const b = ev.target.closest("[data-c]"); if (!b) return;
      cat = cat === b.dataset.c ? "" : b.dataset.c;
      $$("#cats .chip").forEach((x) => x.setAttribute("aria-pressed", x.dataset.c === cat));
      saveDraft();
    };
    $("#stars").onclick = (ev) => {
      const b = ev.target.closest("[data-n]"); if (!b) return;
      imp = Number(b.dataset.n);
      $$("#stars button").forEach((x) => x.classList.toggle("on", Number(x.dataset.n) <= imp));
      saveDraft();
    };

    const collect = () => {
      const fd = new FormData(form);
      const o = { category: cat, importance: imp };
      for (const [k, v] of fd.entries()) o[k] = String(v).trim();
      return o;
    };
    let dt;
    function saveDraft() {
      clearTimeout(dt);
      dt = setTimeout(() => safe.set(DRAFT + date, collect()), 300);
    }
    form.addEventListener("input", saveDraft);

    $("#aiBtn").onclick = async () => {
      const o = collect();
      if (!o.title) { toast("먼저 뉴스 제목을 적어주세요."); return; }
      toast((await copy(buildPrompt(o))) ? "복사했어요. Claude나 ChatGPT에 붙여넣으세요." : "복사에 실패했어요.");
    };

    form.onsubmit = (ev) => {
      ev.preventDefault();
      clearTimeout(dt);
      const o = collect();
      if (!o.title) { toast("뉴스 제목은 꼭 적어주세요."); $("#title").focus(); return; }
      const newDate = /^\d{4}-\d{2}-\d{2}$/.test(o.date) ? o.date : date;
      if (newDate !== date && entries[newDate] && !confirm(`${fmt(newDate)}에 이미 분석이 있어요. 덮어쓸까요?`)) return;
      const prev = entries[date] || {};
      if (newDate !== date) delete entries[date];
      entries[newDate] = Object.assign({}, prev, o, { date: newDate, createdAt: prev.createdAt || Date.now(), updatedAt: Date.now() });
      persist();
      safe.del(DRAFT + date);
      toast(newDate === today() && !prev.createdAt ? `저장 완료! ${streaks().cur}일 연속 🔥` : "저장했어요.");
      location.hash = `#entry/${newDate}`;
    };
  }

  // ---------- 화면: 상세 ----------
  function renderEntry(date) {
    const e = entries[date];
    if (!e) { location.hash = "#history"; return; }
    const url = safeUrl(e.url);
    const age = daysBetween(date, today());
    view.innerHTML = `
      <a href="#history" class="small">← 기록으로</a>
      <div class="card" style="margin-top:10px">
        <div class="meta small muted" style="display:flex;gap:8px;align-items:center;flex-wrap:wrap">
          <span class="tag">${esc(e.category || "기타")}</span>
          <span>${fmt(date, true)}</span>
          ${e.source ? `<span>· ${esc(e.source)}</span>` : ""}
          <span style="color:#f5b301">${"★".repeat(e.importance || 0)}</span>
        </div>
        <h1 style="margin-top:8px">${esc(e.title)}</h1>
        ${url ? `<a href="${esc(url)}" target="_blank" rel="noopener" class="small">기사 원문 보기 ↗</a>` : ""}
        <dl class="detail">
          ${FIELDS.filter((f) => e[f.k]).map((f) => f.k === "terms"
            ? `<dt>${f.label}</dt><dd><div class="chips" style="margin-top:4px">${splitTerms(e.terms).map((t) => `<span class="chip">${esc(t)}</span>`).join("")}</div></dd>`
            : `<dt>${f.label}</dt><dd>${esc(e[f.k])}</dd>`).join("")}
        </dl>
      </div>

      <div class="card ${age >= 7 && !e.followup ? "soft" : ""}">
        <h2>🔁 회고 ${age > 0 ? `<span class="muted small" style="font-weight:400">· ${age}일 지남</span>` : ""}</h2>
        <p class="small muted" style="margin:0 0 8px">시간이 지난 뒤 실제로 어떻게 됐는지, 내 전망이 맞았는지 적어보세요.</p>
        <textarea id="followup" rows="3" placeholder="예: 예상대로 환율이 1,400원 아래로 내려갔다. 다만 수출 영향은 생각보다 작았다.">${esc(e.followup || "")}</textarea>
        <button class="btn" id="saveFollow" style="margin-top:8px">회고 저장</button>
      </div>

      <div class="row" style="margin-bottom:10px">
        <a class="btn" href="#edit/${date}">수정</a>
        <button class="btn" id="share">공유</button>
        <button class="btn" id="aiBtn">AI 프롬프트</button>
      </div>
      <button class="btn danger block" id="del">삭제</button>
    `;
    $("#saveFollow").onclick = () => {
      e.followup = $("#followup").value.trim();
      e.updatedAt = Date.now();
      persist(); toast("회고를 저장했어요.");
      renderEntry(date);
    };
    $("#share").onclick = async () => {
      const text = entryText(e);
      if (navigator.share) { try { await navigator.share({ title: e.title, text }); } catch {} }
      else toast((await copy(text)) ? "내용을 복사했어요." : "복사에 실패했어요.");
    };
    $("#aiBtn").onclick = async () => toast((await copy(buildPrompt(e))) ? "복사했어요. Claude나 ChatGPT에 붙여넣으세요." : "복사에 실패했어요.");
    $("#del").onclick = () => {
      if (!confirm("이 분석을 삭제할까요? 되돌릴 수 없어요.")) return;
      delete entries[date]; persist(); toast("삭제했어요."); location.hash = "#history";
    };
  }

  // ---------- 화면: 기록 ----------
  let histQuery = "", histCat = "";
  function renderHistory() {
    const dates = sortedDates();
    view.innerHTML = `
      <h1>기록</h1>
      <p class="sub">지금까지 ${dates.length}개의 뉴스를 분석했어요.</p>
      <input type="search" id="q" placeholder="제목, 내용, 용어 검색" value="${esc(histQuery)}" style="margin-bottom:10px">
      <div class="chips" id="fc" style="margin-bottom:14px">
        <button class="chip ${histCat === "" ? "on" : ""}" data-c="">전체</button>
        ${CATEGORIES.map((c) => `<button class="chip ${histCat === c ? "on" : ""}" data-c="${c}">${c}</button>`).join("")}
      </div>
      <ul class="entry-list" id="list"></ul>
    `;
    const draw = () => {
      const q = histQuery.toLowerCase();
      const items = dates.filter((d) => {
        const e = entries[d];
        if (histCat && (e.category || "기타") !== histCat) return false;
        if (!q) return true;
        return [e.title, e.source, e.followup, ...FIELDS.map((f) => e[f.k])].join(" ").toLowerCase().includes(q);
      });
      $("#list").innerHTML = items.length ? items.map((d) => {
        const e = entries[d];
        return `<li><a href="#entry/${d}">
          <div class="meta"><span class="tag">${esc(e.category || "기타")}</span><span>${fmt(d, true)}</span>${e.followup ? "<span>· 회고 ✓</span>" : ""}</div>
          <div class="title">${esc(e.title)}</div>
          ${e.summary ? `<div class="sum">${esc(e.summary)}</div>` : ""}
        </a></li>`;
      }).join("") : `<div class="empty">${dates.length ? "조건에 맞는 기록이 없어요." : "아직 기록이 없어요.<br><a href='#edit/" + today() + "'>첫 분석 시작하기</a>"}</div>`;
    };
    $("#q").oninput = (ev) => { histQuery = ev.target.value; draw(); };
    $("#fc").onclick = (ev) => {
      const b = ev.target.closest("[data-c]"); if (!b) return;
      histCat = b.dataset.c;
      $$("#fc .chip").forEach((x) => x.classList.toggle("on", x.dataset.c === histCat));
      draw();
    };
    draw();
  }

  // ---------- 화면: 통계 ----------
  function renderStats() {
    const s = streaks();
    const dates = Object.keys(entries);
    const t = today();
    const month = t.slice(0, 7);
    const thisMonth = dates.filter((d) => d.startsWith(month)).length;
    const daysInMonthSoFar = parse(t).getDate();

    // 최근 20주 잔디
    const weeks = 20;
    const end = parse(t);
    const start = new Date(end); start.setDate(end.getDate() - (weeks * 7 - 1) - end.getDay());
    let cells = "";
    for (let d = new Date(start); d <= end; d.setDate(d.getDate() + 1)) {
      const k = ymd(d);
      cells += `<span class="${entries[k] ? "on" : ""}" title="${k}"></span>`;
    }

    const counts = {};
    dates.forEach((d) => { const c = entries[d].category || "기타"; counts[c] = (counts[c] || 0) + 1; });
    const catRows = Object.entries(counts).sort((a, b) => b[1] - a[1]);
    const max = Math.max(1, ...catRows.map((r) => r[1]));
    const missing = CATEGORIES.filter((c) => !counts[c] && c !== "기타");
    const reviewed = dates.filter((d) => entries[d].followup).length;

    view.innerHTML = `
      <h1>통계</h1>
      <p class="sub">꾸준히 쌓이는 경제 감각을 확인해보세요.</p>
      <div class="streak">
        <div class="stat"><div class="num">${s.cur}</div><div class="lbl">연속 일수</div></div>
        <div class="stat"><div class="num">${s.best}</div><div class="lbl">최장 연속</div></div>
      </div>
      <div class="streak">
        <div class="stat"><div class="num">${thisMonth}<span class="muted" style="font-size:15px">/${daysInMonthSoFar}</span></div><div class="lbl">이번 달</div></div>
        <div class="stat"><div class="num">${reviewed}</div><div class="lbl">회고 완료</div></div>
      </div>

      <div class="card">
        <h2>최근 20주</h2>
        <div class="heatmap">${cells}</div>
        <p class="small muted" style="margin:8px 0 0">칸 하나가 하루예요. 색칠된 날이 분석한 날.</p>
      </div>

      <div class="card">
        <h2>분야별 분석</h2>
        ${catRows.length ? `<div class="bars">${catRows.map(([c, n]) => `
          <div class="b"><span>${esc(c)}</span><div class="track"><div class="fill" style="width:${(n / max) * 100}%"></div></div><span class="n">${n}</span></div>`).join("")}</div>`
          : `<p class="muted small" style="margin:0">아직 데이터가 없어요.</p>`}
        ${dates.length && missing.length ? `<p class="small" style="margin:12px 0 0">아직 안 다룬 분야: <b>${missing.join(", ")}</b> — 다음엔 이쪽 뉴스도 골라보세요!</p>` : ""}
      </div>
    `;
  }

  // ---------- 화면: 용어 ----------
  let termQuery = "";
  function renderTerms() {
    const t = today();
    const [term, desc] = termOfDay(t);
    const mine = {};
    sortedDates().forEach((d) => splitTerms(entries[d].terms).forEach((x) => { (mine[x] = mine[x] || []).push(d); }));
    const mineList = Object.entries(mine).sort((a, b) => b[1].length - a[1].length || a[0].localeCompare(b[0], "ko"));

    view.innerHTML = `
      <h1>경제 용어</h1>
      <p class="sub">분석하며 정리한 용어와 기본 용어 사전이에요.</p>
      <div class="card soft">
        <h2>📖 오늘의 용어</h2>
        <b>${esc(term)}</b>
        <p style="margin:4px 0 0">${esc(desc)}</p>
      </div>
      <div class="card">
        <h2>내가 정리한 용어 <span class="muted small" style="font-weight:400">${mineList.length}개</span></h2>
        ${mineList.length ? `<div class="chips">${mineList.map(([k, ds]) => `<a class="chip" href="#entry/${ds[0]}" style="text-decoration:none">${esc(k)}${ds.length > 1 ? ` · ${ds.length}` : ""}</a>`).join("")}</div>`
          : `<p class="muted small" style="margin:0">분석할 때 ‘관련 경제 용어’ 칸에 적으면 여기에 모여요.</p>`}
      </div>
      <div class="card">
        <h2>용어 사전</h2>
        <input type="search" id="tq" placeholder="용어 검색" value="${esc(termQuery)}" style="margin-bottom:6px">
        <div id="tl"></div>
      </div>
    `;
    const draw = () => {
      const q = termQuery.trim().toLowerCase();
      const list = (window.ECON_TERMS || []).filter(([k, v]) => !q || (k + v).toLowerCase().includes(q));
      $("#tl").innerHTML = list.length ? list.map(([k, v]) => `<div class="term"><b>${esc(k)}</b><p>${esc(v)}</p></div>`).join("") : `<div class="empty">검색 결과가 없어요.</div>`;
    };
    $("#tq").oninput = (ev) => { termQuery = ev.target.value; draw(); };
    draw();
  }

  // ---------- 화면: 설정 ----------
  function renderSettings() {
    const isIOS = /iphone|ipad|ipod/i.test(navigator.userAgent);
    const standalone = matchMedia("(display-mode: standalone)").matches || navigator.standalone;
    view.innerHTML = `
      <h1>설정</h1>
      <p class="sub">데이터는 이 기기에만 저장돼요. 주기적으로 백업해두세요.</p>

      <div class="card">
        <h2>📲 앱 설치</h2>
        ${standalone ? `<p class="small" style="margin:0">이미 앱으로 설치되어 실행 중이에요. ✓</p>` : `
        <div class="ios-tip">
          <p style="margin:0 0 6px"><b>안드로이드 (Chrome)</b><br>오른쪽 위 ⋮ 메뉴 → <b>앱 설치</b> 또는 <b>홈 화면에 추가</b></p>
          <p style="margin:0"><b>아이폰 (Safari)</b><br>아래 공유 버튼 <b>⬆︎</b> → <b>홈 화면에 추가</b></p>
        </div>
        ${!isIOS ? `<button class="btn primary block" id="install2" style="margin-top:12px" ${deferredPrompt ? "" : "hidden"}>지금 설치하기</button>` : ""}`}
      </div>

      <div class="card">
        <h2>💾 백업 · 복원</h2>
        <p class="small muted" style="margin:0 0 10px">다른 기기로 옮기거나, 앱을 지우기 전에 백업 파일을 저장하세요.</p>
        <div class="row">
          <button class="btn" id="exp">백업 파일 저장</button>
          <label class="btn" for="imp" style="cursor:pointer">백업 불러오기</label>
        </div>
        <input type="file" id="imp" accept="application/json,.json" hidden>
        <button class="btn block" id="expTxt" style="margin-top:8px">전체 기록 텍스트로 복사</button>
      </div>

      <div class="card">
        <h2>⏰ 매일 알림 팁</h2>
        <p class="small" style="margin:0">휴대폰 기본 <b>시계/리마인더 앱</b>에 매일 같은 시간(예: 출근길 오전 8시) 반복 알림을 “하루경제”로 만들어두면 습관이 훨씬 잘 붙어요.</p>
      </div>

      <div class="card">
        <h2>정보</h2>
        <p class="small muted" style="margin:0">저장된 분석 ${Object.keys(entries).length}개 · 하루경제 ${APP_VERSION}</p>
        <button class="btn block" id="forceUpdate" style="margin-top:12px">🔄 최신 버전으로 업데이트</button>
        <p class="small muted" style="margin:6px 0 0">화면이 예전 그대로일 때 눌러주세요. 기록은 지워지지 않아요.</p>
        <button class="btn danger block" id="wipe" style="margin-top:12px">모든 데이터 삭제</button>
      </div>
    `;
    const i2 = $("#install2"); if (i2) i2.onclick = doInstall;
    $("#forceUpdate").onclick = async () => {
      toast("최신 버전을 받는 중…");
      try {
        if ("serviceWorker" in navigator) for (const r of await navigator.serviceWorker.getRegistrations()) await r.unregister();
        if (window.caches) for (const k of await caches.keys()) await caches.delete(k);
      } catch {}
      location.replace(location.pathname + "?u=" + Date.now() + "#today");
    };
    $("#exp").onclick = () => {
      const blob = new Blob([JSON.stringify({ app: "haru-econ", version: 1, exportedAt: new Date().toISOString(), entries }, null, 2)], { type: "application/json" });
      const a = document.createElement("a");
      a.href = URL.createObjectURL(blob);
      a.download = `하루경제-백업-${today()}.json`;
      document.body.appendChild(a); a.click(); a.remove();
      setTimeout(() => URL.revokeObjectURL(a.href), 1000);
      toast("백업 파일을 저장했어요.");
    };
    $("#imp").onchange = async (ev) => {
      const file = ev.target.files[0]; if (!file) return;
      try {
        const data = JSON.parse(await file.text());
        const inc = data.entries || data;
        if (typeof inc !== "object" || Array.isArray(inc)) throw new Error("형식 오류");
        let n = 0;
        for (const [d, e] of Object.entries(inc)) {
          if (!/^\d{4}-\d{2}-\d{2}$/.test(d) || !e || typeof e !== "object" || !e.title) continue;
          const cur = entries[d];
          if (!cur || (e.updatedAt || 0) >= (cur.updatedAt || 0)) { entries[d] = Object.assign({}, e, { date: d }); n++; }
        }
        persist(); toast(`${n}개의 기록을 불러왔어요.`); renderSettings();
      } catch { toast("백업 파일을 읽지 못했어요."); }
      ev.target.value = "";
    };
    $("#expTxt").onclick = async () => {
      const txt = sortedDates().map((d) => entryText(entries[d])).join("\n\n────────\n\n");
      toast(txt ? ((await copy(txt)) ? "전체 기록을 복사했어요." : "복사에 실패했어요.") : "아직 기록이 없어요.");
    };
    $("#wipe").onclick = () => {
      if (!confirm("정말 모든 분석 기록을 삭제할까요? 백업하지 않았다면 되돌릴 수 없어요.")) return;
      if (!confirm("마지막 확인: 전부 삭제합니다.")) return;
      entries = {}; persist();
      Object.keys(localStorage).filter((k) => k.startsWith(DRAFT)).forEach((k) => safe.del(k));
      toast("모두 삭제했어요."); renderSettings();
    };
  }

  // ---------- 라우터 ----------
  function route() {
    const [name, arg] = (location.hash.slice(1) || "today").split("/");
    const tab = { edit: "today", entry: "history" }[name] || name;
    $$(".tabbar a").forEach((a) => a.classList.toggle("active", a.dataset.tab === tab));
    ({ today: renderToday, edit: () => renderEdit(arg), entry: () => renderEntry(arg), history: renderHistory, stats: renderStats, terms: renderTerms, settings: renderSettings }[name] || renderToday)();
    window.scrollTo(0, 0);
  }
  window.addEventListener("hashchange", route);

  // 다른 탭/창에서 바뀐 데이터 반영
  window.addEventListener("storage", (ev) => { if (ev.key === KEY) { entries = safe.get(KEY, {}); route(); } });
  // 자정이 지난 뒤 앱으로 돌아오면 날짜 갱신
  let lastDay = today();
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible" && today() !== lastDay) { lastDay = today(); if (!location.hash || location.hash === "#today") route(); }
  });

  // ---------- 설치 ----------
  let deferredPrompt = null;
  const installBtn = $("#installBtn");
  window.addEventListener("beforeinstallprompt", (ev) => {
    ev.preventDefault(); deferredPrompt = ev; installBtn.hidden = false;
    const i2 = $("#install2"); if (i2) i2.hidden = false;
  });
  async function doInstall() {
    if (!deferredPrompt) { location.hash = "#settings"; return; }
    deferredPrompt.prompt();
    await deferredPrompt.userChoice.catch(() => {});
    deferredPrompt = null; installBtn.hidden = true;
  }
  installBtn.onclick = doInstall;
  window.addEventListener("appinstalled", () => { installBtn.hidden = true; toast("설치 완료! 홈 화면에서 실행하세요."); });

  if ("serviceWorker" in navigator && location.protocol !== "file:") {
    // 새 버전의 서비스 워커가 자리 잡으면 한 번 새로고침해서 바로 반영
    const hadController = !!navigator.serviceWorker.controller;
    let reloaded = false;
    navigator.serviceWorker.addEventListener("controllerchange", () => {
      if (hadController && !reloaded) { reloaded = true; location.reload(); }
    });
    navigator.serviceWorker.register("sw.js", { updateViaCache: "none" })
      .then((r) => r.update())
      .catch(() => {});
  }
  if (navigator.storage && navigator.storage.persist) navigator.storage.persist().catch(() => {});

  route();
})();
