// Run with node --test design/timeline-demo/model.test.cjs
const test = require('node:test')
const assert = require('node:assert/strict')
const { Clock, defaults, duration } = require('./model.js')

function playing(t, settings = {}, episode = 0) {
  const c = new Clock({ ...defaults, ...settings })
  c.load(episode, t)
  c.playing = true
  return c
}

test('official intro wins, and undo or re-entry permits review', () => {
  const c = playing(146)
  assert.equal(c.prompt.source, 'official')
  c.advance(5)
  assert.equal(c.time, 241)
  assert.equal(c.undo.seconds, 90)
  c.restore()
  c.advance(3)
  assert.equal(c.time, 154)
  c.seek(500)
  c.seek(155)
  c.advance(1)
  assert.equal(c.time, 156)
})

test('one cancellation covers both windows across a priority change', () => {
  const c = playing(146)
  c.blocked.add(c.prompt.key)
  c.settings.prefer = true
  c.refresh()
  c.advance(7)
  assert.equal(c.prompt, undefined)
  assert.equal(c.time, 153)
  assert.equal(c.undo, null)
})

test('reminders survive the start and use the actual position for undo', () => {
  const c = playing(535, { communityAuto: false })
  c.advance(17)
  assert.equal(c.prompt.key, 'promo')
  c.skip(c.prompt)
  assert.equal(c.undo.seconds, 18)
  c.restore()
  assert.equal(c.time, 552)
  c.advance(19)
  assert.equal(c.prompt, undefined)
})

test('no advance notice still allows automatic and manual skipping', () => {
  for (const communityAuto of [true, false]) {
    const c = playing(535, { communityAuto, communityEarly: false, top: '关闭' })
    assert.equal(c.prompt, undefined)
    c.playing = false
    c.advance(20)
    assert.equal(c.time, 535)
    c.rate = 2
    c.playing = true
    c.advance(2.5)
    assert.equal(c.time, communityAuto ? 570 : 540)
    if (!communityAuto) assert.equal(c.prompt.key, 'promo')
  }
})

test('zero start, whole-video tag, per-kind fallback and switching episodes', () => {
  const c = playing(0, {}, 1)
  assert.ok(c.wholeTag)
  assert.equal(c.prompt.source, 'community')
  c.advance(0)
  assert.equal(c.time, 88)
  assert.equal(c.active.find(s => s.key === 'outro').source, 'official')
  c.load(2)
  assert.equal(c.undo, null)
  assert.equal(c.prompt, undefined)
  assert.equal(c.parts.length + c.list.length, 0)
})

test('point markers never trigger skips, and the credits leave 16 seconds', () => {
  const c = playing(774)
  c.advance(3)
  assert.equal(c.time, 777)
  c.seek(1312)
  c.advance(3)
  assert.equal(duration - c.time, 16)
  assert.ok(c.playing)
  c.advance(16)
  assert.equal(c.playing, false)
})

test('community preference, categories and chapter visibility are independent', () => {
  const c = playing(144, { prefer: true, chapters: false, outro: false })
  assert.equal(c.list.length, 0)
  assert.equal(c.prompt.source, 'community')
  c.advance(5)
  assert.equal(c.time, 239)
  c.advance(1)
  assert.equal(c.time, 240)
  c.seek(1310)
  assert.equal(c.prompt.source, 'official')
})
