// Run at the Gradle root with Node 22+ and @napi-rs/canvas 0.1.80.
// The source image is kept separately from the two prepared launcher layers.
const fs = require('node:fs')
const path = require('node:path')
const {createCanvas, loadImage} = require('@napi-rs/canvas')
const drawPlate = require('./launcher.js')
const output = path.resolve('design/assets/app-icon')
const side = 1024

async function render() {
  fs.mkdirSync(output, {recursive: true})
  const save = (name, layer) => fs.writeFileSync(path.join(output, name), layer.toBuffer('image/png'))
  const plate = createCanvas(side, side)
  const back = plate.getContext('2d')
  drawPlate(back)
  save('icon_bg.png', plate)

  const tv = await loadImage(path.join(__dirname, 'cineperch-tv.png'))
  const layer = createCanvas(side, side)
  const front = layer.getContext('2d')
  front.imageSmoothingQuality = 'high'
  // Normalize the visible bounds on a shared canvas, keeping a little optical headroom.
  const width = 674
  const height = Math.round(width * 915 / 1175)
  front.drawImage(tv, 188, 54, 1175, 915, (side - width) / 2, 492 - height / 2, width, height)
  // Remove nearly transparent fringe pixels before the SDK builds the distance field.
  const pixels = front.getImageData(0, 0, side, side)
  for (let i = 0; i < pixels.data.length; i += 4) {
    if (pixels.data[i + 3] < 16) pixels.data.fill(0, i, i + 4)
  }
  front.putImageData(pixels, 0, 0)
  save('icon_fg2.png', layer)
  back.drawImage(layer, 0, 0)
  save('icon_preview.png', plate)
}

render().catch(error => { console.error(error); process.exitCode = 1 })
