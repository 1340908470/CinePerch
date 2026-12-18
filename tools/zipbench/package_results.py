from pathlib import Path
import csv,zipfile,json
root=Path('dist/ZipDepth-Matrix')
def read(name):
    with (root/name).open(encoding='utf-8-sig') as fp: return list(csv.DictReader(fp))
verified=read('verified.csv')
coverage=read('coverage.csv')
quality=read('quality.csv')
assert len(coverage)==144
assert sum(r['status']=='ok' for r in coverage)==len(quality)==sum(r['hold']=='False' for r in verified)
assert len(verified)==len(set(r['case'] for r in verified))
with (root/'quality-ranked.csv').open('w',newline='') as fp:
    rows=[]
    for r in quality:
        q=[float(r[k]) for k in ('inverse_depth_pearson','ordering12','edge_ordering_4_to_16')]
        rows.append([sum(q)/3,r['width'],r['height'],r['mode'],*q])
    w=csv.writer(fp)
    w.writerow(['equal_weight_mean','width','height','mode','inverse_depth_pearson','ordering12','edge_ordering_4_to_16'])
    w.writerows(sorted(rows,reverse=True))
with zipfile.ZipFile(root/'ZipDepth-B3110.zip','w',zipfile.ZIP_DEFLATED,compresslevel=4) as z:
    for name in ['quality-ranked.csv','quality.csv','coverage.csv','verified.csv','fps.csv','sha256.json','runs.jsonl','detail.png','detail-preview.png']:
        z.write(root/name,name)
    for file in root.glob('*-[1-5].png'): z.write(file,'comparisons/'+file.name)
    for file in (root/'raw').glob('*.csv'): z.write(file,'samples/'+file.name)
    for file in (root/'raw').glob('*.log'): z.write(file,'logs/'+file.name)
    z.write('tools/zipbench/README.md','README.md')
with zipfile.ZipFile(root/'ZipDepth-B3110.zip') as z:
    assert z.testzip() is None
    assert sum(x.startswith('samples/') for x in z.namelist())==len(verified)
    print(len(verified),'traces',sum(int(r['n']) for r in verified),'timed frames',len(z.namelist()),'files')
