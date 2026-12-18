"""Compare old and current measurement sets separately. Never infer missing timings."""
import json, csv, sys, hashlib
from PIL import Image, ImageDraw, ImageFont
import numpy as np,cv2,re
from pathlib import Path
p=Path('.local/npu/hi')
images=['eth3d_kicker','eth3d_pipes','meerkat','summer_room','waymo_147','waymo_9']
truth={}
for f in Path('.local/npu/reference').glob('*.npz'):
    a=np.load(f)
    if 'mask' in a:
        d=np.zeros(a['mask'].shape,np.float32)
        d[a['mask']]=a['value']
    else:d=a['data']
    truth[f.stem]=d
def corr(x,y):return np.corrcoef(x.ravel(),y.ravel())[0,1]
def assess(x,d):
    pred=cv2.resize(x,d.shape[::-1],interpolation=cv2.INTER_LINEAR)
    k=(d>0)&np.isfinite(d)
    score=corr(pred[k],1/d[k])
    hits=tot=0
    for y,z in ((d,pred),(d.T,pred.T)):
        a,b=y[:,12:],y[:,:-12]
        keep=(a>0)&(b>0)&(np.maximum(a,b)>1.05*np.minimum(a,b))
        hits+=(((a-b)*(z[:,12:]-z[:,:-12])<0)&keep).sum()
        tot+=keep.sum()
    return score,hits/tot

root=Path('dist/ZipDepth-Matrix')
legacy='--legacy' in sys.argv
out=root/'previous' if legacy else root
out.mkdir(exist_ok=True,parents=True)
if not legacy: images.append('astronaut')
names=['书架与桌沿','管道与遮挡','动物毛发','室内小物件','道路边缘','护栏与车辆','人物与头发']
source=Path('.local/npu-hi/src/main/assets')
def data():
    if legacy:
        for f in p.glob('qnnstrict*.bin'):
            w,h=map(int,f.stem[9:].split('x'))
            yield w,h,'balanced',f
    else:
        done={r['case'] for r in map(json.loads,(root/'runs.jsonl').read_text().splitlines()) if r.get('ok')}
        for f in sorted((root/'raw').glob('*.bin')):
            if f.stem not in done: continue
            size,mode=f.stem.split('_',1)
            w,h=map(int,size.split('x'))
            yield w,h,mode,f
entries=sorted(data(),key=lambda item:item[0]*item[1])
if not entries: sys.exit('No depth outputs for this run')
def maps(w,h,m,f):
    return np.memmap(f,mode='r',dtype='>f4' if legacy else '<f4',shape=(len(images),h,w))
def edge(z,d):
    # Only compare adjacent pairs with valid reference. Scores are not hair labels.
    pred=cv2.resize(z,d.shape[::-1])
    hits=total=0
    for x,y in ((pred,d),(pred.T,d.T)):
        for step in (4,8,12,16):
            a,b=y[:,step:],y[:,:-step]
            k=(a>0)&(b>0)&(np.maximum(a,b)>1.1*np.minimum(a,b))
            hits+=(((a-b)*(x[:,step:]-x[:,:-step])<0)&k).sum()
            total+=k.sum()
    return hits/total if total>=50 else np.nan
rows=[]
cache={}
digests={}
for item in entries:
    w,h,m,f=item
    with f.open("rb") as stream: digest=hashlib.file_digest(stream,"sha256").hexdigest()
    digests[f.stem]=digest
    if digest in cache:
        rows.append([w,h,m,*cache[digest]])
        continue
    z=maps(*item)
    scores=[]
    for i,key in enumerate(images):
        if key not in truth: continue
        x=z[i].astype('f')
        d=truth[key]
        scores.append([*assess(x,d),edge(x,d)])
    rows.append([w,h,m,*np.nanmean(scores,axis=0),*[x[0] for x in scores]])
    cache[digest]=rows[-1][3:]
(out/'sha256.json').write_text(json.dumps(digests,indent=2))
with (out/'quality.csv').open('w',newline='') as fp:
    writer=csv.writer(fp)
    writer.writerow(['width','height','mode','inverse_depth_pearson','ordering12','edge_ordering_4_to_16','kicker','pipes','waymo147','waymo9'])
    writer.writerows(rows)
def font(sz):
    return ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',sz)
def plot(items,title,path):
    tw,th=282,188
    gap=12
    canvas=Image.new('RGB',(52+(len(items)+1)*(tw+gap),142+len(images)*(th+38)+52),'#101622')
    g=ImageDraw.Draw(canvas)
    def label(x,y,t,sz=18,c='#e6eef8'): g.text((x,y),t,font=font(sz),fill=c)
    label(26,16,title,30)
    label(26,66,'同一场景逐图按 2%–98% 分位归一化    ·    亮处较近，暗处较远    ·    仅展示相对深度',17,'#a5b7cd')
    for j,txt in enumerate(['输入图像']+[f'{w} × {h}' for w,h,m,f in items]):
        label(26+j*(tw+gap),105,txt,19,'#71e4cf')
    for i,key in enumerate(images):
        y=140+i*(th+38)
        img=Image.open(next(source.glob(key+'.*'))).convert('RGB')
        for j,item in enumerate([None]+items):
            if item is None: cell=img
            else:
                z=maps(*item)[i].astype('f')
                a,b=np.percentile(z,[2,98])
                cell=Image.fromarray(np.clip((z-a)*255/max(b-a,1e-7),0,255).astype('uint8')).resize(img.size,Image.Resampling.BILINEAR).convert('RGB')
            cell.thumbnail((tw,th),Image.Resampling.LANCZOS)
            x=26+j*(tw+gap)
            canvas.paste(cell,(x+(tw-cell.width)//2,y+(th-cell.height)//2))
        label(26,y+th+3,names[i],16,'#bfd1e2')
    label(26,canvas.height-40,'ZipDepth   /   PICO B3110   /   QNN HTP FP16     ·     '+('历史测试，非本轮矩阵结果' if legacy else '本轮真机深度图'),16,'#92a5ba')
    canvas.save(out/path)
    if legacy:
        canvas.thumbnail((1100,720))
        canvas.save(out/'preview.png')
for mode in sorted(set(x[2] for x in entries)):
    group=[x for x in entries if x[2]==mode]
    for i in range(0,len(group),7):
        plot(group[i:i+7],('历史实测' if legacy else '矩阵实测')+'   /   '+mode+'   /   相对深度对比',f'{mode}-{i//7+1}.png')
