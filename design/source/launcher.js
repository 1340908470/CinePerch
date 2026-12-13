// Original BiCoBiCo vector artwork. All stops are Display P3 coordinates.
function artwork(g, plane, draft = false) {
  const ink = ([r,green,b], a = 1) => 'color(display-p3 ' + [r,green,b].map(c => c/255).join(' ') + ' / ' + a + ')'
  const fill = (p,paint) => { g.fillStyle = paint; g.fill(p) }
  const stroke = (p,paint,width) => { g.strokeStyle = paint; g.lineWidth = width; g.stroke(p) }
  const rect = (x,y,w,h,r) => { const p=new Path2D(); p.roundRect(x,y,w,h,r); return p }
  const gradient = (x1,y1,x2,y2,stops) => {
    const v = g.createLinearGradient(x1,y1,x2,y2)
    for (const [pos,rgb,a] of stops) v.addColorStop(pos,ink(rgb,a))
    return v
  }
  const vertical = (a,b,stops) => gradient(512,a,512,b,stops)
  const W = [255,255,255], N = [33,20,107]
  g.lineCap = g.lineJoin = 'round'
  const circle = new Path2D()
  circle.arc(512,512,512,0,Math.PI*2)
  if (plane === 0) {
    fill(circle,vertical(0,1024,[[0,[235,37,111]],[.5,[255,79,145]],[1,[255,161,179]]]))
    return
  }
  g.clip(circle)
  if (plane === 1) {
    const feet = vertical(687,791,[[0,[165,87,164]],[.52,[232,182,221]],[1,W]])
    for (const x of [306,630]) fill(rect(x,681,88,110,39),feet)
    const antenna = new Path2D('M365 235 L463 351 M659 235 L561 351')
    stroke(antenna,vertical(215,354,[[0,W],[.62,[250,240,255]],[1,[192,149,211]]]),54)
    const body = rect(201,336,622,406,111)
    fill(body,draft ? ink(W) : vertical(336,742,[[0,[230,235,255]],[.5,W],[1,[255,233,247]]]))
    if (draft) return
    g.save()
    g.clip(body)
    // Bevels and reflection are kept entirely inside the case.
    stroke(body,vertical(336,742,[[0,W],[.34,[249,249,255]],[.84,[255,225,247]],[1,[237,184,225]]]),21)
    stroke(body,vertical(336,742,[[0,W],[.70,W,.8],[1,[254,228,242]]]),7)
    fill(body,gradient(205,540,819,540,[[0,[255,189,213],.24],[.11,W,0],[.78,W,0],[1,[211,163,234],.29]]))
    g.restore()
    return
  }

  // A separate curved visor floats above the complete TV shell.
  const lens = new Path2D('M512 396 C647 396 717 403 753 447 C794 497 777 598 730 645 C694 681 634 686 574 661 Q512 635 450 661 C390 686 330 681 294 645 C247 598 230 497 271 447 C307 403 377 396 512 396 Z')
  fill(lens,draft ? ink(N) : vertical(401,680,[[0,[25,22,93]],[.52,[66,54,201]],[1,[124,85,255]]]))
  g.save()
  g.clip(lens)
  if (!draft) {
    const gleam = g.createRadialGradient(333,654,5,333,654,226)
    gleam.addColorStop(0,ink([43,190,255],.95))
    gleam.addColorStop(1,ink([64,104,255],0))
    fill(lens,gleam)
    const tint = g.createRadialGradient(709,660,0,709,660,235)
    tint.addColorStop(0,ink([236,86,245],.93))
    tint.addColorStop(1,ink([152,52,241],0))
    fill(lens,tint)
    const reflection = new Path2D('M212 360 L820 360 L820 444 Q561 415 222 566 Z')
    fill(reflection,gradient(276,425,549,534,[[0,[159,198,255],.50],[.60,[161,194,255],.14],[1,W,0]]))
    stroke(lens,vertical(396,675,[[0,[53,37,150]],[.54,[32,31,135]],[1,[83,56,197],.7]]),20)
    stroke(lens,vertical(396,675,[[0,[24,17,82]],[.40,[61,44,166]],[1,[104,82,210]]]),9)
    stroke(new Path2D('M291 446 C327 414 420 411 489 411'),gradient(291,443,490,410,[[0,W,0],[.25,W,.74],[1,W,0]]),6)
  }
  const eyes = new Path2D('M355 529 L431 493 M593 493 L669 529')
  stroke(eyes,ink(W),40)
  const smile = new Path2D('M454 566 C457 609 499 606 512 570 C525 606 567 609 570 566')
  stroke(smile,ink(W),23)
  g.restore()
}
