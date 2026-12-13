// Run from Gradle root. Requires Node 22 and a Chromium with Display P3 Canvas2D.
const fs = require('node:fs'), path = require('node:path'), zlib = require('node:zlib')
const {execFileSync} = require('node:child_process')
const {pathToFileURL} = require('node:url')
const ref = '.agents/skills/pico-spatial-app-designer/design/design-reference/app-icon/references/'
const work = path.resolve('.scratch/app-icon-work')
const output = path.resolve('design/assets/app-icon')
for (const d of [work,output]) fs.mkdirSync(d,{recursive:true})
const chrome = process.env.CHROME_PATH || path.join(process.env.ProgramFiles || '', 'Google', 'Chrome', 'Application', 'chrome.exe')
const mesh = Array.from(fs.readFileSync(ref+'mesh.svg','utf8').matchAll(/<path d="([^"]+)"/g), m=>m[1])
const draft = process.argv.includes('--draft')
function render(mesh,draft) {
  const canvas=document.createElement('canvas'),S=4,side=1024,w=side*S
  canvas.width=canvas.height=w
  const g=canvas.getContext('2d',{colorSpace:'display-p3',willReadFrequently:true})
  if(g.getContextAttributes().colorSpace!=='display-p3') throw Error('P3 canvas required')
  g.scale(S,S)
  const layers=[]
  function exportPixels() {
    const pix=g.getImageData(0,0,w,w,{colorSpace:'display-p3'}).data
    const bytes=new Uint8Array(side*side*4)
    for(let y=0,i=0;y<w;y+=S) for(let x=0;x<w;x+=S,i+=4) {
      let r=0,green=0,b=0,a=0
      for(let k=0;k<S;k++) for(let t=(y+k)*w*4+x*4,end=t+S*4;t<end;t+=4) {
        const v=pix[t+3]
        a+=v;r+=v*pix[t];green+=v*pix[t+1];b+=v*pix[t+2]
      }
      bytes[i+3]=Math.round(a/(S*S))
      if(bytes[i+3]) {
        bytes[i]=Math.round(r/a);bytes[i+1]=Math.round(green/a);bytes[i+2]=Math.round(b/a)
      }
    }
    let out=''
    for(let i=0;i<bytes.length;i+=32768) out+=String.fromCharCode(...bytes.subarray(i,i+32768))
    layers.push(btoa(out))
  }
  for(let i=0;i<=2;i++){
    g.clearRect(0,0,side,side);g.save();artwork(g,i,draft);g.restore()
    if(!draft) exportPixels()
  }
  g.clearRect(0,0,side,side)
  for(let i=0;i<=2;i++){ g.save();artwork(g,i,draft);g.restore() }
  g.translate(-.595,-.595)
  g.strokeStyle='rgba(24,14,50,.52)';g.lineWidth=1.5
  for(const p of mesh) g.stroke(new Path2D(p))
  exportPixels()
  document.body.textContent=layers.join('|')
}
const page=path.join(work,'render.html')
fs.writeFileSync(page,'<body><script>'+fs.readFileSync(path.join(__dirname,'launcher.js'),'utf8')+
  '\ntry{('+render.toString()+')('+JSON.stringify(mesh)+','+draft+')}catch(e){document.body.textContent=e.stack}</script></body>')
const html=execFileSync(chrome,['--headless','--disable-gpu','--disable-background-networking','--no-first-run','--no-default-browser-check','--user-data-dir='+path.join(work,'browser'),'--dump-dom',pathToFileURL(page).href],{maxBuffer:40*1024*1024,encoding:'utf8',windowsHide:true,timeout:65000})
const raw=html.match(/<body>([^<]+)/)?.[1]
if (!raw || raw.length<1024*1024) throw Error(html.slice(0,330))
const layers=raw.split('|').map(s=>Buffer.from(s,'base64'))
const u32=n=>{const b=Buffer.alloc(4); b.writeUInt32BE(n); return b}
function chunk(name,b) {
  const bytes=Buffer.concat([Buffer.from(name),b])
  return Buffer.concat([u32(b.length),bytes,u32(zlib.crc32(bytes))])
}
// The numeric samples were authored and read in P3. Carry the reference ICC for that color space.
const board=fs.readFileSync(ref+'style-board.png')
const at=board.indexOf('iCCP')-4
if(at<0) throw Error('Missing P3 profile')
const icc=board.subarray(at,at+board.readUInt32BE(at)+12)
function save(file,rgba) {
  const data=Buffer.alloc(1024*4097)
  for(let y=0;y<1024;y++) {
    const dest=y*4097,src=y*4096
    data[dest]=1
    for(let x=0;x<4096;x++) data[dest+1+x]=rgba[src+x]-(x<4?0:rgba[src+x-4])
  }
  const header=Buffer.concat([u32(1024),u32(1024),Buffer.from([8,6,0,0,0])])
  const png=Buffer.concat([board.subarray(0,8),chunk('IHDR',header),icc,chunk('IDAT',zlib.deflateSync(data,{level:9})),chunk('IEND',Buffer.alloc(0))])
  fs.writeFileSync(file,png)
}
save(path.join(work,draft?'construction.png':'grid.png'),layers.pop())
if(!draft){
  const composite=Buffer.from(layers[0])
  layers.forEach((pixels,i)=>{
    save(path.join(output,['icon_bg.png','icon_fg2.png','icon_fg3.png'][i]),pixels)
    if(i===0) return
    for(let k=0;k<composite.length;k+=4) {
      const a=pixels[k+3]
      if(!a) continue
      if(composite[k+3]!==255) throw Error('Artwork beyond solid circular core')
      for(let c=0;c<3;c++) composite[k+c]=Math.round((pixels[k+c]*a+composite[k+c]*(255-a))/255)
    }
  })
  save(path.join(output,'icon_preview.png'),composite)
}
