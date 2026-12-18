"""Build a clean, deduplicated table from completed attempts, validating per-frame traces."""
from pathlib import Path
from matrix import SIZES,MODES
import json,csv,hashlib,math
from statistics import mean
root=Path('dist/ZipDepth-Matrix')
rows={}
for r in map(json.loads,(root/'runs.jsonl').read_text().splitlines()):
    if r.get('ok') and 'fullMin' in r: rows[r['case']]=r
by_size={}
for key,r in rows.items():
    with (root/'raw'/(key+'.csv')).open() as fp: trace=list(csv.DictReader(fp))
    assert len(trace)==r['n']
    for k in ('full','infer'):
        values=sorted(float(p[k+'Ms']) for p in trace)
        assert all(x>0 and math.isfinite(x) for x in values)
        assert min(values)==r[k+'Min'] and max(values)==r[k+'Max']
        assert abs(mean(values)-r[k])<1e-5
        assert values[math.ceil(len(trace)*.95)-1]==r[k+'95']
    if not r['hold']:
        with (root/'raw'/(key+'.bin')).open('rb') as file: digest=hashlib.file_digest(file,'sha256').hexdigest()
        by_size.setdefault((r['w'],r['h']),set()).add(digest)
        r['digest']=digest
cols=['case','w','h','mode','hold','warm','n','paced','load']
for k in ('full','infer'):
    cols.extend(k+x for x in ('Min','','50','95','Max','FpsMin','Fps','FpsMax'))
cols+=['pacedSamplesPerSecApprox','rssMiB','freeMiBMin','freeMiBMax','skinMin','skinMax','batteryCMin','batteryCMax','statusMin','statusMax','cdspMin','cdspMax','firstQuarter','lastQuarter','slowdownPct','digest']
with (root/'verified.csv').open('w',newline='',encoding='utf-8-sig') as fp:
    writer=csv.writer(fp)
    writer.writerow(cols)
    for r in rows.values():
        if r['hold'] and r['n']>300:
            r['pacedSamplesPerSecApprox']=r['n']/60
        r['rssMiB']=r.get('rssKiB',0)/1024
        writer.writerow([round(r[k],4) if type(r.get(k))==float else r.get(k) for k in cols])
print(len(rows),'verified,',len(by_size),'sizes,',sum(len(d)>1 for d in by_size.values()),'with differing maps')
for fps in (24,30,60,90,120):
    options=[r for r in rows.values() if r['n']>=300 and r['full95']<=1000/fps and not r['hold']]
    best=max(options,key=lambda r:(r['w']*r['h'],-r['full95']),default={})
    print(fps,best.get('case'),best.get('full95'))
