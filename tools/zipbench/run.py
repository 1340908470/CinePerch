"""Run from the repository root. One explicit wireless B3110 only, no device discovery."""
from matrix import SIZES, MODES
from pathlib import Path
import argparse, subprocess, time, re, json, csv, sys, statistics, ipaddress

parser=argparse.ArgumentParser()
parser.add_argument('endpoint')
parser.add_argument('--min-pixels',type=int,default=0)
parser.add_argument('--limit',type=int,default=0)
parser.add_argument('--port',default='5041')
parser.add_argument('--output',default='dist/ZipDepth-Matrix')
parser.add_argument('--hold',action='store_true',help='run the best qualifying cases again for 60 seconds')
parser.add_argument('--cool-wait',type=int,default=0,help='maximum seconds to wait per hot preflight')
args=parser.parse_args()
ip,port=args.endpoint.split(':')
assert ipaddress.ip_address(ip).is_private and 0<int(port)<65536
root=Path(args.output)
root.mkdir(parents=True,exist_ok=True)
raw=root/'raw'
raw.mkdir(exist_ok=True)
adb=['.local/android/platform-tools/adb.exe','-P',args.port,'-s',args.endpoint]
def call(*cmd,timeout=15):
    return subprocess.check_output(adb+list(cmd),stderr=subprocess.STDOUT,timeout=timeout,encoding='utf8',errors='replace').strip()
def shell(*cmd):
    return call('shell',*cmd)
def snapshot():
    report=shell('dumpsys','thermalservice')
    sensor=re.findall(r'Temperature\{mValue=([\d.]+), mType=3, mName=skin,',report)
    level=int(re.search(r'Thermal Status: (\d+)',report)[1])
    cooling=re.findall(r'CoolingDevice\{mValue=(\d+), mType=\d+, mName=cdsp(?:_hw)?\}',report)
    battery=shell('dumpsys','battery')
    mem=int(re.search(r'MemAvailable:\s+(\d+)',shell('cat','/proc/meminfo'))[1])//1024
    return dict(status=level,skin=float(sensor[-1]),batteryC=int(re.search(r'temperature: (\d+)',battery)[1])/10,
                charge=int(re.search(r'level: (\d+)',battery)[1]),freeMiB=mem,cdsp=max(map(int,cooling),default=None))
def unsafe(s):
    if s['status']>=5: return 'thermal emergency'
    if s['status']>=4 or s['batteryC']>=43: return 'thermal'
    if s['charge']<=15: return 'battery'
    if s['freeMiB']<800: return 'memory'
    return ''
log=root/'runs.jsonl'
def rows():
    return [json.loads(x) for x in log.read_text().splitlines()] if log.exists() else []
def store(row):
    with log.open('a',encoding='utf8') as fp: print(json.dumps(row,ensure_ascii=True),file=fp)
    print(row['case'],row.get('error') or ('%.2f ms P95 %.2f ms'%(row['full'],row['full95'])),flush=True)
def export():
    entries=rows()
    fields=sorted(set().union(*(x.keys() for x in entries)))
    with (root/'timing.csv').open('w',newline='') as fp:
        out=csv.DictWriter(fp,fields)
        out.writeheader()
        out.writerows(entries)
    seen={x['case']:x for x in entries}
    with (root/'coverage.csv').open('w',newline='') as fp:
        out=csv.writer(fp)
        out.writerow(['case','status','reason'])
        for w,h in SIZES:
            for mode in MODES:
                case=f'{w}x{h}_{mode}'
                row=seen.get(case,{})
                out.writerow([case,'ok' if row.get('ok') else 'stopped' if row else 'pending',row.get('error','')])
def cases():
    if not args.hold:
        return [(w,h,m) for w,h in SIZES for m in MODES]
    picks=set()
    # Include the fastest low-resolution floor even if no 60 FPS case qualified.
    completed=[r for r in rows() if r.get('ok') and 'fullMin' in r and not r['hold'] and r['n']>=300]
    for w,h in [(256,256),(384,384),(448,256),(256,448),(576,320),(448,448)]:
        found=[r for r in completed if (r['w'],r['h'])==(w,h)]
        if found:
            best=min(found,key=lambda r:r['full95'])
            picks.add((w,h,best['mode']))
            if (w,h) in ((576,320),(448,448),(256,256)):
                picks.add((w,h,'sustained_high_performance'))
    for fps in (24,30,60,90,120):
        for orient in (-1,0,1):
            choices=[r for r in rows() if r.get('ok') and 'fullMin' in r and not r['hold'] and r['n']>=300
                and r['full95']<=1000/fps and (r['w']>r['h'])-(r['w']<r['h'])==orient]
            if choices:
                best=max(choices,key=lambda r:(r['w']*r['h'],-r['full95']))
                picks.add((best['w'],best['h'],best['mode']))
    return sorted(picks,key=lambda x:(x[0]*x[1],x))
def run():
    assert shell('getprop','ro.product.model')=='B3110' and shell('getprop','ro.soc.model')=='SM8850P'
    done={r['case'] for r in rows() if (r.get('ok') and 'fullMin' in r and (raw/(r['case']+'.csv')).exists()) or r.get('permanent')}
    installed=False
    attempted=0
    for w,h,m in cases():
        case=f'{w}x{h}_{m}'+('_hold' if args.hold else '')
        if case in done or w*h < args.min_pixels: continue
        if args.limit and attempted>=args.limit: return
        attempted+=1
        pre=snapshot()
        row=dict(case=case,w=w,h=h,mode=m,hold=args.hold,started=time.time(),before=pre)
        deadline=time.monotonic()+args.cool_wait
        while unsafe(pre)=='thermal' and time.monotonic()<deadline:
            print('Cooling',pre,flush=True)
            time.sleep(min(20,max(0,deadline-time.monotonic())))
            pre=snapshot()
            row.update(before=pre,started=time.time())
        why=unsafe(pre)
        if why:
            store(dict(row,error='preflight '+why))
            print(pre,flush=True)
            return
        if pre['freeMiB']<800+w*h*200/1048576:
            store(dict(row,error='insufficient available memory for safe attempt'))
            continue
        if not installed:
            assert 'Success' in call('install','-r','-t','.local/zip-matrix/build/outputs/apk/debug/ZipMatrix-debug.apk',timeout=120)
            installed=True
        command=['shell','am','instrument','-w','-e','w',str(w),'-e','h',str(h),'-e','mode',m,
                 '-e','save','0' if args.hold else '1','-e','hold',str(int(args.hold)),
                 'lab.zipmatrix/ink.tooru.bicobico.player.Bench']
        print('START',case,pre,flush=True)
        samples=[pre]
        with subprocess.Popen(adb+command,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,encoding='utf8',errors='replace') as proc:
            try:
                while True:
                    try:
                        output=proc.communicate(timeout=2)[0]
                        break
                    except subprocess.TimeoutExpired:
                        snap=snapshot()
                        samples.append(snap)
                        reason=unsafe(snap)
                        if reason or time.time()-row['started']>240:
                            row['error']=reason or 'timeout'
                            shell('am','force-stop','lab.zipmatrix')
                            output=proc.communicate(timeout=15)[0]
                            break
            finally:
                if proc.poll() is None:
                    proc.kill()
                    shell('am','force-stop','lab.zipmatrix')
        samples.append(snapshot())
        for key in ('skin','batteryC','freeMiB','status','cdsp','charge'):
            values=[x[key] for x in samples if x[key] is not None]
            if values:
                row[key+'Min']=min(values)
                row[key+'Max']=max(values)
        row.update(after=samples[-1],peakSkin=max(x['skin'] for x in samples),minFreeMiB=min(x['freeMiB'] for x in samples),
                   maxCdspCooling=max((x['cdsp'] for x in samples if x['cdsp'] is not None),default=None))
        (raw/(case+'.log')).write_text(output+'\n'+json.dumps(samples),encoding='utf8')
        match=re.search(r'ZIPRESULT (\{.*\})',output)
        if 'error' not in row:
            if match: row.update(json.loads(match[1]))
            else: row['error']='instrumentation ended without result: '+output[-300:]
        if row.get('ok'):
            trace=raw/(case+'.csv')
            call('pull','/sdcard/Android/data/lab.zipmatrix/files/samples.csv',str(trace))
            with trace.open() as stream:
                points=list(csv.DictReader(stream))
            assert len(points)==row['n']
            for key in ('infer','full'):
                series=[float(x[key+'Ms']) for x in points]
                assert min(series)==row[key+'Min'] and max(series)==row[key+'Max']
            row['slowdownPct']=100*(row['lastQuarter']/row['firstQuarter']-1)
            if not args.hold:
                dest=raw/(case+'.bin')
                call('pull','/sdcard/Android/data/lab.zipmatrix/files/maps.bin',str(dest),timeout=120)
                assert dest.stat().st_size==7*w*h*4
        elif 'thermal' not in row['error'].lower() and 'memory' not in row['error'].lower() and 'Java heap reserve' not in row['error']:
            row['permanent']=True
        store(row)
        export()
        if unsafe(samples[-1]) or 'thermal' in row.get('error','').lower(): return
        if 'Java heap reserve' in row.get('error',''): continue
        if len(rows())>=4 and all(r.get('permanent') for r in rows()[-4:]): return
try: run()
finally: export()
