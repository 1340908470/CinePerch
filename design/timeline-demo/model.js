// All positions are media seconds. The artwork and episode names are fictional.
const duration = 1421
const episodes = ['穿越云海', '风起之时', '静默航线']
const chapters = [
  [0, '启航之前'],
  [151, '片头曲'],
  [241, '驶入云海'],
  [632, '风暴之眼'],
  [951, '远方的灯塔'],
  [1315, '片尾曲'],
  [1405, '云端彩蛋'],
]
const defaults = {
  top: '常驻',
  chapters: true,
  official: true,
  community: true,
  prefer: false,
  next: false,
  officialAuto: true,
  communityAuto: true,
  officialEarly: true,
  communityEarly: true,
  officialSeconds: 5,
  communitySeconds: 5,
  intro: true,
  outro: true,
  promo: true,
  interaction: true,
  highlight: true,
}
const names = { intro: '片头', outro: '片尾', promo: '推广', interaction: '互动', highlight: '高光' }
const sources = { official: '官方', community: '空降助手' }
const inside = (t, s) => t >= s.start && t < s.end
class Clock {
  constructor(settings) {
    this.settings = settings
    this.load(0, 535)
  }
  load(ep, t = 0) {
    this.ep = ep
    this.time = t
    this.playing = false
    this.rate = 1
    this.undo = null
    this.blocked = new Set()
    this.skipped = new Set()
    this.refresh()
  }
  refresh() {
    const p = this.settings
    const start = this.ep === 1 ? 0 : 151
    const segments = [
      ['official', 'intro', start, start + 90],
      ['official', 'outro', 1315, 1405],
      ['community', 'intro', Math.max(0, start - 2), start + 88],
      ['community', 'promo', 540, 570],
      ['community', 'highlight', 775, 775],
      ['community', 'interaction', 1032, 1036],
      ['community', 'outro', 1313, 1402],
    ]
    // A whole-video community tag is metadata, separate from playable ranges.
    this.wholeTag = this.ep === 1 && p.community ? '全片标签 · 原创动画' : ''
    this.parts =
      this.ep === 2
        ? []
        : segments
            .filter(([source, key]) => p[source] && (source === 'official' || p[key]))
            .filter(
              ([source, key]) =>
                !(
                  this.ep === 1 &&
                  ((source === 'official' && key === 'intro') || (source === 'community' && key === 'outro'))
                ),
            )
            .map(([source, key, start, end]) => ({ source, key, start, end, point: key === 'highlight' }))
    for (const part of this.parts) {
      part.dim = this.parts.some(
        (other) =>
          other.key === part.key &&
          other.source !== part.source &&
          other.source === (p.prefer ? 'community' : 'official'),
      )
    }
    this.active = this.parts.filter((s) => !s.dim && !s.point).sort((a, b) => a.start - b.start)
    this.list =
      p.chapters && this.ep !== 2
        ? chapters
            .map(([start, title], i) => ({
              start,
              end: chapters[i + 1]?.[0] ?? duration,
              title,
            }))
            .filter((c, i) => this.ep !== 1 || i !== 0)
        : []
    if (this.ep === 1 && this.list.length) {
      this.list[0].start = 0
      this.list[0].end = 90
      this.list[1].start = 90
    }
  }
  get prompt() {
    const p = this.settings
    return this.active.find(
      (s) =>
        !this.blocked.has(s.key) &&
        this.time < s.end &&
        this.time >= s.start - (p[s.source + 'Early'] ? p[s.source + 'Seconds'] : 0),
    )
  }
  seek(t) {
    this.time = Math.min(duration, Math.max(0, t))
    this.undo = null
    // A cancellation lasts through both source windows, until the viewer leaves.
    for (const key of this.blocked) {
      const group = this.parts.filter((s) => s.key === key)
      if (!group.some((s) => this.time >= s.start - 15 && this.time < s.end)) this.blocked.delete(key)
    }
    for (const s of this.parts) {
      if (this.skipped.has(s.key) && inside(this.time, s)) this.blocked.add(s.key)
    }
  }
  skip(part) {
    if (part.point) {
      this.seek(part.start)
      return
    }
    const from = this.time
    this.seek(part.end)
    if (from >= part.end) return
    this.skipped.add(part.key)
    this.blocked.add(part.key)
    this.undo = { from, part, seconds: part.end - from }
  }
  restore() {
    const { from, part } = this.undo
    this.seek(from)
    this.blocked.add(part.key)
  }
  advance(delta) {
    if (!this.playing) return
    const end = Math.min(duration, this.time + delta * this.rate)
    for (const s of this.active) {
      if (
        this.settings[s.source + 'Auto'] &&
        !this.blocked.has(s.key) &&
        this.time < s.end &&
        end >= s.start
      ) {
        this.time = Math.max(this.time, s.start)
        this.skip(s)
        return
      }
    }
    this.time = end
    for (const key of this.blocked) {
      if (!this.parts.some((s) => s.key === key && end < s.end)) this.blocked.delete(key)
    }
    if (end === duration) this.playing = false
  }
}
if (typeof module !== 'undefined') module.exports = { Clock, defaults, duration }
