"""Choose only verified cases, with sustained results reported separately."""
import csv,json
from pathlib import Path
from matrix import SIZES,MODES
root=Path('dist/ZipDepth-Matrix')
rows=[json.loads(line) for line in (root/'runs.jsonl').read_text().splitlines()]
passed={r['case']:r for r in rows if r.get('ok') and 'fullMin' in r and r.get('n',0)>=300}
with (root/'fps.csv').open('w',newline='') as fp:
    out=csv.writer(fp)
    out.writerow(['orientation','fps','budgetMs','best300','p95Ms','bestSustained','worstP95Ms','qualifyingCases'])
    for orient in ('square','wide','tall','any'):
        for fps in (24,30,60,90,120):
            budget=1000/fps
            candidates=[]
            for key,r in passed.items():
                if r['hold'] or r['full95']>budget: continue
                w,h=r['w'],r['h']
                shape='square' if w==h else 'wide' if w>h else 'tall'
                if orient not in (shape,'any'): continue
                hold=passed.get(key+'_hold')
                worst=max(hold['full95'],r['full95']) if hold is not None else float('inf')
                candidates.append((w*h,-r['full95'],key,worst))
            best=max(candidates,default=None)
            held=max((c for c in candidates if c[3]<=budget),default=None)
            out.writerow([orient,fps,round(budget,3),best[2] if best else '',round(-best[1],3) if best else '',
                          held[2] if held else '',round(held[3],3) if held else '',len(candidates)])
