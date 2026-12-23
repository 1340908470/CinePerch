// CinePerch's circular gradient plate. The frosted TV is a separate spatial layer.
const {Path2D} = require('@napi-rs/canvas')

module.exports = function drawPlate(g) {
  const disc = new Path2D()
  disc.arc(512, 512, 512, 0, 2 * Math.PI)
  const sky = g.createLinearGradient(65, 206, 959, 818)
  sky.addColorStop(0, '#ff76aa')
  sky.addColorStop(.35, '#ed8fcc')
  sky.addColorStop(.62, '#a296f4')
  sky.addColorStop(1, '#54b8fa')
  g.fillStyle = sky
  g.fill(disc)
  g.save()
  g.clip(disc)

  function light(x, y, r, rgb, alpha) {
    const glow = g.createRadialGradient(x, y, 0, x, y, r)
    glow.addColorStop(0, 'rgba(' + rgb + ',' + alpha + ')')
    glow.addColorStop(1, 'rgba(' + rgb + ',0)')
    g.fillStyle = glow
    g.fillRect(0, 0, 1024, 1024)
  }
  light(306, 32, 530, '255,216,225', .6)
  light(940, 376, 494, '100,209,255', .91)
  light(178, 824, 389, '255,94,154', .56)
  light(646, 868, 492, '82,110,254', .65)
  light(506, 614, 421, '46,42,148', .49)
  const rim = g.createLinearGradient(0, 0, 0, 1024)
  rim.addColorStop(0, '#ffffff90')
  rim.addColorStop(.65, '#ffffff10')
  rim.addColorStop(1, '#cedcff66')
  g.strokeStyle = rim
  g.lineWidth = 6
  g.stroke(disc)
  g.restore()
}
