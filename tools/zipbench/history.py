"""Extract earlier inference-only records. Do not merge these with pipeline timings."""
import re,csv
from pathlib import Path
p=Path('.local/npu')
out=Path('dist/ZipDepth-Matrix/previous')
out.mkdir(exist_ok=True,parents=True)
with (out/'inference-only.csv').open('w',newline='') as fp:
    writer=csv.writer(fp)
    writer.writerow(['log','size','modeLabel','n','load_ms','inference_ms','p50_ms','p95_ms','theoretical_fps'])
    files=[(p/f'qnnstrictFix{m}.txt','256x256',m) for m in ('balanced','high_performance','burst')]
    files.append((p/'qnnstrictLong.txt','256x256','balanced'))
    files.extend((f,f.stem[9:],'balanced') for f in sorted((p/'hi').glob('qnnstrict*.txt')))
    for f,size,mode in files:
        text=f.read_text(encoding='utf-8-sig')
        load=float(re.search(r'load ms=([\d.]+)',text)[1])
        n,avg,med,p95=re.search(r'n=(\d+) first=[\d.]+ avg=([\d.]+) p50=([\d.]+) p95=([\d.]+)',text).groups()
        writer.writerow([f.name,size,mode,n,*[round(float(x),3) for x in (load,avg,med,p95,1000/float(avg))]])
