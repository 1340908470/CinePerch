const $ = (id) => document.getElementById(id)
const main = document.querySelector('main')
const icons = {
  play: '<path fill="currentColor" d="M6 4q0-2 2-1l13 8q1.5 1 0 2L8 21q-2 1-2-1Z"/>',
  pause: '<path stroke-width="5" d="M7 5v14M17 5v14"/>',
  skip: '<path d="m6 5 9 7-9 7M18 5v14"/>',
  star: '<path d="m12 1 3.4 7.1 7.6 1.1-5.5 5.4 1.3 7.5L12 18.5 5.2 22l1.3-7.5L1 9.2l7.6-1.1Z"/>',
  layers: '<path d="m2 7 10-5 10 5-10 5zM2 12l10 5 10-5M2 17l10 5 10-5"/>',
  focus: '<path d="M9 3H3v6m12-6h6v6M3 15v6h6m6 0h6v-6M3 3l6 6m6 6 6 6"/>',
  collapse: '<path d="M3 9h6V3m6 18v-6h6M3 3l6 6m6 6 6 6M3 15v6h6m6-18h6v6"/>',
  volume: '<path d="M3 9h4l5-5v16l-5-5H3zM16 8a6 6 0 0 1 0 8m3-11a10 10 0 0 1 0 14"/>',
  mute: '<path d="M3 9h4l5-5v16l-5-5H3zM16 9l6 6m0-6-6 6"/>',
  eye: '<path d="M1 12Q12-4 23 12 12 28 1 12Z"/><circle cx="12" cy="12" r="3"/>',
  settings:
    '<path d="M3 6h6m4 0h8M3 12h11m4 0h3M3 18h3m4 0h11"/><circle cx="11" cy="6" r="2"/><circle cx="16" cy="12" r="2"/><circle cx="8" cy="18" r="2"/>',
  eq: '<path stroke-width="2.6" d="M4 10v5m5-10v14m6-11v9m5-7v4"/>',
  undo: '<path d="M4 12a8 8 0 1 1 3 6M4 5v7h7"/>',
  close: '<path d="m5 5 14 14M19 5 5 19"/>',
  bolt: '<path d="M14 2 4 14h7l-1 8 10-13h-7z"/>',
}
const icon = (name) => '<svg viewBox="0 0 24 24" aria-hidden="true">' + icons[name] + '</svg>'
const ten = (forward) =>
  '<svg viewBox="0 0 24 24"><path ' +
  (forward ? 'transform="translate(24 0) scale(-1 1)"' : '') +
  ' d="M4 9a9 9 0 1 1-.25 6M4 3v6h6"/><text x="6.8" y="16.5" fill="currentColor" stroke="none" font-size="10">10</text></svg>'
const pad = (n) => String(n).padStart(2, '0')
const fmt = (t) => pad(Math.floor(t / 60)) + ':' + pad(Math.floor(t % 60))
const clamp = (n, min, max) => Math.max(min, Math.min(max, n))
const pct = (t) => (100 * t) / duration + '%'
const colors = { official: 'var(--gold)', community: 'var(--mint)', up: 'var(--blue)' }
const key = ['CinePerch', 'timeline', 'demo', 'v1'].join('.')
let prefs = { ...defaults },
  db,
  version = 0,
  saves = Promise.resolve(),
  changed = false
try {
  Object.assign(prefs, JSON.parse(localStorage.getItem(key)))
} catch {}
const clock = new Clock({ ...prefs })
const p = clock.settings
let tab = '章节',
  settingTab = '其他设置',
  scene = '',
  drag = null,
  hidden = false,
  full = false,
  hold = false
let collapseTimer, undoTimer, advanceTimer, lastUndo, lastPrompt, osdTimer, lastTick
let volume = 70,
  dan = false,
  quality = '1080P'
async function initStorage() {
  try {
    db = await window.kettu?.use('db')
    if (!db) return
    const doc = await db.get('preferences', 'player')
    version = doc?.version || 0
    if (doc && !changed && !scene) {
      Object.assign(prefs, doc.value)
      Object.assign(p, prefs)
      render()
    }
    if (changed) save()
  } catch {
    db = null
  }
}
function save() {
  changed = true
  try {
    localStorage.setItem(key, JSON.stringify(prefs))
  } catch {}
  if (db)
    saves = saves
      .then(async () => {
        await db.set('preferences', 'player', { ...prefs }, { baseVersion: version })
        version = (await db.get('preferences', 'player')).version
      })
      .catch(() => osd('仅本次预览有效'))
}
function change(k, v) {
  prefs[k] = p[k] = v
  save()
  render(true)
}
function osd(msg) {
  clearTimeout(osdTimer)
  $('osd').textContent = msg
  $('osd').hidden = false
  osdTimer = setTimeout(() => ($('osd').hidden = true), 1500)
}
function glyph(id, name, label) {
  $(id).innerHTML = icon(name)
  $(id).title = label
  $(id).setAttribute('aria-label', label)
}
function pills(k, choices) {
  return choices
    .map(
      ([v, title]) =>
        `<button data-k="${k}" data-v="${v}" class="${p[k] === v ? 'selected' : ''}" aria-pressed="${p[k] === v}">${title}</button>`,
    )
    .join('')
}
const topModes = ['常驻', '跟随控制栏', '关闭'].map((x) => [x, x])
function toggle(k, label) {
  return `<div class="row"><span>${label}</span><button role="switch" data-k="${k}" aria-label="${label}" aria-checked="${p[k]}"></button></div>`
}
function settingsGroup(k, label) {
  const sec = k + 'Seconds'
  return `<div class="group">${toggle(k, label)}${
    p[k]
      ? `
    <div class="pills">${pills(k + 'Auto', [
      [true, '自动跳过'],
      [false, '提醒跳过'],
    ])}</div>
    ${toggle(k + 'Early', '提前提醒')}
    ${p[k + 'Early'] ? `<div class="row"><span>提前秒数</span><button data-k="${sec}" data-v="${p[sec] - 1}" ${p[sec] <= 1 ? 'disabled' : ''}>−</button>${p[sec]} 秒<button data-k="${sec}" data-v="${p[sec] + 1}" ${p[sec] >= 15 ? 'disabled' : ''}>＋</button></div>` : ''}
    ${
      k === 'community'
        ? `<div class="pair">${Object.entries(names)
            .map(
              ([id, title]) =>
                `<button data-k="${id}" aria-pressed="${p[id]}" class="${p[id] ? 'selected' : ''}">${title}</button>`,
            )
            .join('')}</div><small>高光仅定位，整片标签不参与跳过。</small>`
        : ''
    }`
      : ''
  }</div>`
}
function panel(keep = false) {
  const pos = keep ? $('body').scrollTop : 0
  const settings = tab === '设置'
  $('panel').classList.toggle('popup', settings)
  $('settings').classList.toggle('selected', settings)
  const tabs = settings
    ? ['关闭', '播放', '弹幕', '其他设置', '3D']
    : ['简介', '选集', ...(p.chapters ? ['章节'] : []), '相关']
  $('tabs').innerHTML = tabs
    .map(
      (t) =>
        `<button data-tab="${t}" aria-label="${t}" class="${t === (settings ? settingTab : tab) ? 'selected' : ''}">${t === '关闭' ? icon('close') : t}</button>`,
    )
    .join('')
  let html = ''
  if (settings) {
    if (settingTab === '其他设置')
      html = `
      <div class="group"><h3>顶部进度条</h3><div class="pills">${pills('top', topModes)}</div>${toggle('chapters', '视频章节')}</div>
      ${p.official && p.community && (p.intro || p.outro) ? toggle('prefer', '优先使用空降助手的片头片尾数据') : ''}
      ${settingsGroup('community', '空降助手')}${settingsGroup('official', '跳过片头片尾')}
      <small>关闭提前提醒仍会在片段起点执行所选模式。</small>`
    if (settingTab === '播放')
      html = toggle('next', '自动连播') + '<h3>播放速度</h3><div class="pair">' + speedButtons() + '</div>'
    if (settingTab === '弹幕')
      html = '<button data-tool="dan">弹幕模拟 · ' + (dan ? '已开启' : '已关闭') + '</button>'
    if (settingTab === '3D') html = '<p>当前为单目演示画面。空间景深和双目舒适度需在头显上验证。</p>'
  } else if (tab === '章节') {
    html =
      `<div class="about"><span>UP 主章节与看点</span><span>${clock.list.length} 个章节</span></div>${clock.wholeTag ? '<div class="about">' + clock.wholeTag + '</div>' : ''}` +
      (clock.list
        .map(
          (c, i) =>
            `<button class="chapter" data-jump="${c.start}"><span>${pad(i + 1)}</span>${c.title}${c.start === 632 ? '<small class="spot">看点</small>' : ''}<time>${fmt(c.start)}</time></button>`,
        )
        .join('') || '<p>本集暂无章节</p>')
  } else if (tab === '简介') {
    html = `<h2>云海航线</h2><b>第 ${clock.ep + 1} 集　${episodes[clock.ep]}</b><p>一艘飞船从海港起航，追寻风暴彼端的灯塔。</p><p>原创示意画面 · 模拟时钟<br>拖动画面或下方进度条预览，双击画面播放或暂停，长按临时加速。</p>`
  } else {
    html =
      '<div class="about">' +
      (tab === '选集' ? '全 3 集' : '同系列短片') +
      '</div>' +
      episodes
        .map(
          (name, i) =>
            `<button class="chapter ${i === clock.ep ? 'selected' : ''}" data-ep="${i}"><span>${pad(i + 1)}</span>${name}</button><div class="about">${['双来源标注', '零秒片头 · 分别补缺', '无标注'][i]}</div>`,
        )
        .join('')
  }
  $('body').innerHTML = html
  $('body').scrollTop = pos
}
function currentTab() {
  return p.chapters ? '章节' : '简介'
}
$('tabs').onclick = (e) => {
  const t = e.target.closest('button')?.dataset.tab
  if (!t) return
  if (t === '关闭') tab = currentTab()
  else if (tab === '设置') settingTab = t
  else tab = t
  panel()
  paint()
}
main.addEventListener('click', (e) => {
  const b = e.target.closest('button')
  if (!b) return
  const { k, v, jump, ep, rate, tool } = b.dataset
  if (k) change(k, v == null ? !p[k] : k === 'top' ? v : JSON.parse(v))
  if (jump != null) seek(+jump)
  if (ep != null) {
    if (scene) {
      scene = ''
      Object.assign(p, prefs)
      for (const b of $('examples').children) b.classList.remove('selected')
      $('guide').textContent = '已退出临时示例，当前使用已保存的播放设置。'
    }
    load(+ep, 0, clock.playing)
  }
  if (rate) {
    clock.rate = +rate
    $('popover').hidden = true
    panel(true)
    paint()
  }
  if (tool) $(tool).click()
})
function tip(msg, color = 'var(--pink)') {
  $('tip').style.setProperty('--tone', color)
  $('tip').innerHTML = msg
}
function overview() {
  tip(
    [
      clock.parts.some((s) => s.source === 'community') ? '<b style="color:var(--mint)">空降助手</b>' : '',
      clock.parts.some((s) => s.source === 'official') ? '<b style="color:var(--gold)">官方片头片尾</b>' : '',
      clock.list.length ? '<b style="color:var(--blue)">UP 主章节</b>' : '',
      '全片进度',
    ]
      .filter(Boolean)
      .join('　·　'),
  )
}
function expand() {
  clearTimeout(collapseTimer)
  if (!$('layer').classList.contains('open')) overview()
  $('layer').classList.add('open')
}
function collapse() {
  clearTimeout(collapseTimer)
  $('layer').classList.remove('open')
}
function leave() {
  clearTimeout(collapseTimer)
  collapseTimer = setTimeout(() => {
    if (!drag && !$('layer').matches(':hover,:has(:focus-visible)')) collapse()
  }, 420)
}
$('layer').onpointerenter = expand
$('layer').onpointerleave = leave
$('layer').onfocusin = expand
$('layer').onfocusout = leave
function tracks() {
  const rows = []
  function row(html, src) {
    const sourceLabel = src ? `<strong style="color:${colors[src]}">${sources[src]}</strong>` : ''
    if (html) rows.push(`<div class="track" style="--n:${rows.length + 1}">${sourceLabel}${html}</div>`)
  }
  const dims = (s, tone) => `--x:${pct(s.start)};--w:${pct(s.end - s.start)};--tone:${tone}`
  row(
    clock.list
      .map(
        (c, i) =>
          `<button data-short="${c.title.slice(0, 2)}" class="chapterBlock ${c.end - c.start < 110 ? 'short' : ''}" style="${dims(c, colors.up)}" data-c="${i}" aria-label="章节 ${c.title} ${fmt(c.start)}"><span>${c.end - c.start === 90 ? c.title.slice(0, 2) : c.title}</span></button>`,
      )
      .join(''),
  )
  for (const src of ['official', 'community']) {
    row(
      clock.parts
        .map((s, i) => {
          if (s.source !== src) return ''
          const cls = s.dim ? ' dim' : ''
          const tone = colors[src]
          const name = sources[src] + ' · ' + names[s.key]
          if (s.point)
            return `<button class="point" style="--x:${pct(s.start)}" data-s="${i}" aria-label="${name} 定位 ${fmt(s.start)}">${icon('star')}<em>高光</em></button>`
          const toneKey = { promo: '#64f3cb', interaction: '#c6acff' }[s.key] || tone
          return `<div aria-hidden="true" class="mark${cls}" style="${dims(s, toneKey)}"></div>
        <button data-kind="${s.key}" class="end${cls}${s.start === 0 ? ' zero' : ''}" data-s="${i}" style="--x:${pct(s.end)};--tone:${toneKey};--label:${pct(s.start)}" aria-label="${name} 跳至结束 ${fmt(s.end)}">${icon('skip')}<em>${names[s.key]}</em></button>`
        })
        .join(''),
      src,
    )
  }
  $('layer').style.setProperty('--rows', rows.length)
  $('stack').innerHTML = rows.join('')
  for (const b of $('stack').querySelectorAll('button:not(:disabled)')) {
    const c = clock.list[b.dataset.c],
      s = clock.parts[b.dataset.s]
    b.onpointerenter = b.onfocus = () => {
      expand()
      if (c)
        tip(
          `<b>UP 主${c.start === 632 ? '看点' : '章节'} · ${c.title}</b>　${fmt(c.start)} – ${fmt(c.end)}<span class="detail">　点击从此处播放</span>`,
          colors.up,
        )
      else
        tip(
          `<b>${sources[s.source]} · ${names[s.key]}</b>　${fmt(s.start)}${s.point ? '　仅定位' : ' – ' + fmt(s.end) + (s.dim ? ' · 备用' : '') + '<span class="detail">　跳至结束 ' + fmt(s.end) + '</span>'}`,
          colors[s.source],
        )
    }
    if (b.classList.contains('end')) b.previousElementSibling.onpointerenter = b.onpointerenter
    b.onclick = () => {
      if (c) seek(c.start)
      else {
        clock.skip(s)
        paint()
      }
    }
  }
  overview()
}
function notifySkip() {
  const toast = $('toast')
  const undo = clock.undo
  if (undo !== lastUndo) {
    lastUndo = undo
    clearTimeout(undoTimer)
    if (undo)
      undoTimer = setTimeout(() => {
        clock.undo = null
        paint()
      }, 6500)
  }
  const s = clock.prompt
  const auto = s && p[s.source + 'Auto']
  const left = s ? Math.ceil(s.start - clock.time) : 0
  const signature =
    drag || (!undo && !s)
      ? ''
      : undo
        ? 'undo' + undo.from + undo.part.end
        : [s.key, s.source, auto, left > 0].join()
  if (signature !== lastPrompt) {
    lastPrompt = signature
    toast.hidden = !signature
    if (!signature) return
    toast.getAnimations().forEach((a) => a.cancel())
    if (undo) {
      const n = Math.round(undo.seconds * 10) / 10
      toast.innerHTML = `<div><b>已跳过${names[undo.part.key]} · ${n} 秒</b><small>${sources[undo.part.source]}　${fmt(undo.from)} → ${fmt(undo.part.end)}</small></div><button id="restore">${icon('undo')}撤销</button>`
      $('restore').onclick = () => {
        clock.restore()
        paint()
      }
    } else {
      toast.innerHTML = `${left > 0 ? '<div class="ring"><b></b></div>' : ''}
        <div><b>${left > 0 ? (auto ? '即将跳过' : '即将进入') : '可跳过'}${names[s.key]}</b>
        <small>${sources[s.source]} · ${auto ? '自动' : '手动'}跳过　${fmt(s.end)}</small></div>
        ${!auto || left <= 0 ? '<button id="skipNow" class="go">跳过</button>' : ''}
        <button id="cancel">取消本次</button>`
      $('cancel').onclick = () => {
        clock.blocked.add(s.key)
        paint()
      }
      if ($('skipNow'))
        $('skipNow').onclick = () => {
          clock.skip(s)
          paint()
        }
    }
    toast.animate(
      [
        { opacity: 0, transform: 'translateX(26px)' },
        { opacity: 1, transform: 'translateX(0)' },
      ],
      { duration: 270, easing: 'ease-out' },
    )
  }
  const ring = toast.querySelector('.ring')
  if (signature && !undo && ring && left > 0) {
    ring.style.setProperty('--tone', colors[s.source])
    ring.style.setProperty('--remaining', ((s.start - clock.time) * 100) / p[s.source + 'Seconds'] + '%')
    ring.firstElementChild.textContent = left
  }
}
function paint() {
  const t = drag ? drag.time : clock.time
  main.style.setProperty('--pos', pct(t))
  $('elapsed').textContent = fmt(t)
  for (const bar of [$('seek'), $('line')]) {
    bar.setAttribute('aria-valuenow', Math.floor(t))
    bar.setAttribute('aria-valuetext', fmt(t))
  }
  const index = clock.list.findIndex((c) => inside(Math.min(t, duration - 0.001), c))
  const c = clock.list[index]
  document.querySelectorAll('[data-c]').forEach((b, i) => b.classList.toggle('current', i === index))
  document.querySelectorAll('[data-jump]').forEach((b, i) => {
    if (b.classList.contains('selected') !== (i === index)) {
      b.classList.toggle('selected', i === index)
      b.firstElementChild.innerHTML = i === index ? icon('eq') : pad(i + 1)
      if (i === index) {
        b.setAttribute('aria-current', 'true')
        const box = $('body'),
          r = b.getBoundingClientRect(),
          v = box.getBoundingClientRect()
        if (r.top < v.top || r.bottom > v.bottom) box.scrollTop += r.top - v.top - 15
      } else b.removeAttribute('aria-current')
    }
    if (i === index) b.style.setProperty('--fraction', (t - c.start) / (c.end - c.start))
  })
  $('preview').hidden = !drag
  if (drag) {
    $('preview').lastElementChild.textContent = fmt(t) + (c ? ' · ' + c.title : '')
    $('preview').firstElementChild.style.backgroundPosition = pct(t) + ' center'
  }
  const label = clock.playing ? '暂停' : clock.time === duration ? '重播' : '播放'
  if ($('play').title !== label) glyph('play', clock.playing ? 'pause' : 'play', label)
  $('speed').textContent = (hold ? 3 : clock.rate) + '×'
  notifySkip()
  if (clock.time === duration && p.next && clock.ep < 2 && !advanceTimer) {
    advanceTimer = setTimeout(() => {
      advanceTimer = null
      if (clock.time === duration && p.next && !drag) load(clock.ep + 1, 0, true)
    }, 900)
  }
}
function showControls(on) {
  hidden = !on
  main.classList.toggle('hide', hidden)
  glyph('visibility', 'eye', on ? '隐藏控制栏' : '显示控制栏')
  $('visibility').classList.toggle('selected', hidden)
  $('layer').hidden = p.top === '关闭' || (p.top === '跟随控制栏' && hidden)
  if ($('layer').hidden) collapse()
  if (hidden) $('popover').hidden = true
}
function render(keep = false) {
  clock.refresh()
  updateGuide()
  if (!p.chapters && tab === '章节') tab = '简介'
  $('mode').innerHTML = pills('top', topModes)
  $('caption').innerHTML =
    `<small>云海航线　/　第 ${pad(clock.ep + 1)} 集</small><strong>${episodes[clock.ep]}</strong>`
  $('quality').textContent = quality
  glyph('volume', volume ? 'volume' : 'mute', '模拟音量')
  glyph('focus', full ? 'collapse' : 'focus', full ? '退出聚焦模式' : '聚焦模式')
  showControls(!hidden)
  panel(keep)
  tracks()
  paint()
}
function load(ep, t = 0, play = false) {
  clearTimeout(advanceTimer)
  advanceTimer = null
  drag = null
  hold = false
  collapse()
  clock.load(ep, t)
  clock.playing = play
  lastTick = performance.now()
  render()
  if (play) {
    clock.advance(0)
    paint()
  }
}
function seek(t) {
  clock.seek(t)
  paint()
}
function togglePlay() {
  if (clock.time >= duration) load(clock.ep, 0, false)
  clock.playing = !clock.playing
  lastTick = performance.now()
  clock.advance(0)
  paint()
}
function tick() {
  const now = performance.now()
  const delta = (now - lastTick) / 1000
  lastTick = now
  if (clock.playing && !drag && !document.hidden) {
    clock.advance(hold ? (delta * 3) / clock.rate : delta)
    paint()
  }
}
function bindDrag(el) {
  const screen = el === $('picture')
  let down, holdTimer, clickTimer
  function preview(e) {
    const dx = e.clientX - down.x
    if (screen && !drag && Math.abs(dx) < 6) return
    clearTimeout(holdTimer)
    hold = false
    const t = clamp(down.base + (dx * duration) / down.width, 0, duration)
    drag = { time: t }
    if (el === $('line')) tip('<b>全片进度</b>　' + fmt(t) + ' / ' + fmt(duration))
    paint()
  }
  el.onpointerdown = (e) => {
    if (e.button || !e.isPrimary) return
    const box = screen ? el.getBoundingClientRect() : el.firstElementChild.getBoundingClientRect()
    const x = e.clientX - box.left
    const near = Math.abs(x - (clock.time / duration) * box.width) < 16
    down = { x: e.clientX, base: screen || near ? clock.time : (duration * x) / box.width, width: box.width }
    el.setPointerCapture(e.pointerId)
    if (screen)
      holdTimer = setTimeout(() => {
        if (clock.playing) {
          hold = true
          osd('临时 3×')
        }
      }, 460)
    else preview(e)
  }
  el.onpointermove = (e) => {
    if (down) preview(e)
    else if (el === $('line')) {
      const r = el.firstElementChild.getBoundingClientRect()
      tip(
        '<b>全片进度</b>　' +
          fmt(clamp((e.clientX - r.left) / r.width, 0, 1) * duration) +
          ' / ' +
          fmt(duration),
      )
    }
  }
  function finish(e, cancel) {
    if (!down) return
    clearTimeout(holdTimer)
    if (!cancel && drag) preview(e)
    down = null
    if (drag) {
      if (!cancel) clock.seek(drag.time)
      drag = null
    } else if (!cancel && !hold && screen) {
      if (clickTimer) {
        clearTimeout(clickTimer)
        clickTimer = null
        togglePlay()
      } else
        clickTimer = setTimeout(() => {
          clickTimer = null
          showControls(hidden)
        }, 250)
    }
    hold = false
    paint()
    if (el === $('line') && !$('layer').matches(':hover')) leave()
  }
  el.onpointerup = (e) => finish(e, false)
  el.onlostpointercapture = el.onpointercancel = (e) => finish(e, true)
  if (!screen)
    el.onkeydown = (e) => {
      const t = { ArrowRight: clock.time + 5, ArrowLeft: clock.time - 5, Home: 0, End: duration }[e.key]
      if (t != null) {
        e.preventDefault()
        seek(t)
      }
    }
}
for (const id of ['seek', 'picture', 'line']) bindDrag($(id))
$('back').innerHTML = ten(false)
$('forward').innerHTML = ten(true)
$('back').onclick = () => seek(clock.time - 10)
$('forward').onclick = () => seek(clock.time + 10)
$('play').onclick = togglePlay
$('visibility').onclick = () => showControls(hidden)
glyph('settings', 'settings', '播放设置')
$('settings').onclick = () => {
  tab = tab === '设置' ? currentTab() : '设置'
  settingTab = '其他设置'
  panel()
  paint()
  if (tab === '设置' && !full && innerWidth <= 900)
    $('panel').scrollIntoView({ block: 'nearest', behavior: 'smooth' })
}
function focusMode(value) {
  full = value
  main.classList.toggle('full', full)
  tab = currentTab()
  render()
}
$('focus').onclick = () => focusMode(!full)
function speedButtons() {
  return [0.5, 1, 1.5, 2, 3]
    .map((r) => `<button class="${clock.rate === r ? 'selected' : ''}" data-rate="${r}">${r}×</button>`)
    .join('')
}
function pop(kind, html) {
  const menu = $('popover')
  menu.hidden = !menu.hidden && menu.dataset.kind === kind
  menu.dataset.kind = kind
  menu.innerHTML = html
}
$('speed').onclick = () => pop('rate', speedButtons())
$('volume').onclick = () => {
  pop('volume', `模拟音量　<input aria-label="音量" type="range" value="${volume}">`)
  $('popover').firstElementChild.oninput = (e) => {
    volume = +e.target.value
    glyph('volume', volume ? 'volume' : 'mute', '模拟音量')
  }
}
document.addEventListener('pointerdown', (e) => {
  if (!e.target.closest('#popover,#speed,#volume')) $('popover').hidden = true
})
$('stereo').onclick = () => {
  tab = '设置'
  settingTab = '3D'
  panel()
}
$('quality').onclick = () => {
  quality = quality === '1080P' ? '720P' : '1080P'
  $('quality').textContent = quality
  osd('模拟画质 · ' + quality)
}
$('dan').onclick = () => {
  dan = !dan
  $('dan').classList.toggle('selected', dan)
  if (tab === '设置') panel()
  osd(dan ? '弹幕已开启 · 本集暂无弹幕' : '弹幕已关闭')
}
document.onkeydown = (e) => {
  if (e.key === 'Escape') {
    collapse()
    $('popover').hidden = true
    showControls(true)
    focusMode(false)
  }
  if (e.code === 'Space' && !e.target.closest('button,input')) {
    e.preventDefault()
    togglePlay()
  }
}
// Presets change only the running sample. Only explicit settings edits are saved.
const examples = [
  ['倒计时取消', 535, '播放到 09:00 前点「取消本次」，推广会继续播放。'],
  ['提醒归零', 538, '倒计时结束后仍需手动跳过，按钮保留到 09:30。', { communityAuto: false }],
  ['撤销回看', 552, '从推广中段跳到 09:30，点「撤销」返回 09:12，也可拖回这一区间。'],
  ['双来源冲突', 146, '在「其他设置」切换优先来源。'],
  ['拖动联动', 625, '拖动底栏或画面，越过 10:32，预览和左侧高亮会同步切换。'],
  ['片尾彩蛋', 1313, '播完剩余画面后才按连播设置切集。'],
  ['零秒片头', 0, '第 2 集只有社区片头和官方片尾。点播放，从 00:00 直接跳至 01:28。', {}, 1],
  ['无标注', 535, '第 3 集没有标注，只保留全片进度。可在左侧「选集」切回。', {}, 2],
]
$('quick').innerHTML = icon('bolt') + '快速体验'
$('examples').innerHTML = examples.map(([label], i) => `<button data-scene="${i}">${label}</button>`).join('')
function scenario(i) {
  const entry = examples[i]
  scene = entry?.[0] || ''
  Object.assign(
    p,
    entry ? { ...defaults, top: prefs.top, next: prefs.next, prefer: prefs.prefer, ...entry[3] } : prefs,
  )
  hidden = false
  full = false
  main.classList.remove('full')
  tab = currentTab()
  $('popover').hidden = true
  load(entry?.[4] || 0, entry?.[1] ?? 535, [0, 1, 5].includes(i))
  if (i === 2) {
    clock.skip(clock.prompt)
    clock.playing = true
    paint()
  }
  if (i === 3 && !$('layer').hidden) {
    expand()
    collapseTimer = setTimeout(() => {
      if (!$('layer').matches(':hover')) collapse()
    }, 4500)
  }
  for (const b of $('examples').children) b.classList.toggle('selected', +b.dataset.scene === i)
  if (innerWidth <= 900 || i === 3) main.scrollIntoView({ block: 'start', behavior: 'smooth' })
}
function updateGuide() {
  const entry = examples.find(([label]) => label === scene)
  const key = scene === '双来源冲突' ? 'intro' : scene === '片尾彩蛋' ? 'outro' : null
  let message = entry?.[2]
  if (key) {
    const segment = clock.active.find((s) => s.key === key)
    if (segment) {
      const tail = key === 'outro' ? '，保留 ' + (duration - segment.end) + ' 秒' : '，只提醒一次'
      message =
        '当前采用' +
        sources[segment.source] +
        names[key] +
        ' ' +
        fmt(segment.start) +
        ' 至 ' +
        fmt(segment.end) +
        tail +
        '。' +
        message
    } else message = '当前没有启用的' + names[key] + '标记。'
  }
  $('guide').textContent = entry
    ? '临时示例 · ' + message
    : '悬停播放器上方的胶囊条展开各轨，点击章节或片段尾端跳转。单击画面显隐控制栏，双击播放或暂停。'
}
$('examples').onclick = (e) => {
  if (e.target.dataset.scene != null) scenario(+e.target.dataset.scene)
}
$('reset').onclick = () => scenario(-1)
scenario(-1)
initStorage()
setInterval(tick, 50)
