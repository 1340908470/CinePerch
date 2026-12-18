"""Render aligned crops of the recorded depth arrays with shared source coordinates."""
from pathlib import Path
import numpy as np,cv2,sys
from PIL import Image,ImageFont,ImageDraw
root=Path('dist/ZipDepth-Matrix')
source=Path('.local/npu-hi/src/main/assets')
cells=[(6,'astronaut.png','人物轮廓',(0,.0,.9,1)),(6,'astronaut.png','头发边缘',(.265,.02,.54,.30)),
       (1,'eth3d_pipes.png','管道接头',(.31,.19,.69,.76)),(5,'waymo_9.png','细杆与护栏',(.43,.48,.73,.93)),
       (3,'summer_room.jpg','室内小物件',(.13,.29,.87,.72)),(2,'meerkat.jpg','毛发与洞口',(.09,.23,.91,.73))]
def plot(sizes,filename):
    cell=250
    canvas=Image.new('RGB',(44+(cell+14)*(1+len(sizes)),160+len(cells)*(cell+38)),'#101622')
    g=ImageDraw.Draw(canvas)
    def label(x,y,t,sz=17,c='#e8eef8'): g.text((x,y),t,font=ImageFont.truetype('C:/Windows/Fonts/msyh.ttc',sz),fill=c)
    label(22,15,'ZipDepth   /   局部深度对比',28)
    label(22,62,'PICO B3110     ·     QNN HTP FP16    /    balanced     ·     每幅完整深度图以 2% 和 98% 分位映射灰度，近亮远暗',16,'#a8bdd4')
    for col,title in enumerate(['输入局部']+[size.replace('x',' × ') for size in sizes]):
        label(22+col*(cell+14),100,title,19,'#7ce6d0')
    for row,(idx,name,desc,rect) in enumerate(cells):
        y=134+row*(cell+38)
        src=Image.open(source/name).convert('RGB')
        for col,size in enumerate([None]+sizes):
            img=src
            if size:
                w,h=map(int,size.split('x'))
                z=np.memmap(root/'raw'/(size+'_balanced.bin'),mode='r',dtype='<f4',shape=(7,h,w))[idx]
                a,b=np.percentile(z,[2,98])
                img=Image.fromarray(np.clip((z-a)*255/max(1e-8,b-a),0,255).astype('uint8')).resize(src.size,Image.Resampling.BILINEAR)
            crop=img.crop(tuple(round(t*v) for t,v in zip(rect,src.size*2)))
            ratio=cell/max(crop.size)
            crop=crop.resize(tuple(round(ratio*v) for v in crop.size),Image.Resampling.LANCZOS)
            canvas.paste(crop,(22+col*(cell+14)+(cell-crop.width)//2,y+(cell-crop.height)//2))
        label(22,y+cell+3,desc)
    canvas.save(root/(filename+'.png'))
    canvas.thumbnail((920,980))
    canvas.save(root/(filename+'-preview.png'))
plot(sys.argv[2:],sys.argv[1])
