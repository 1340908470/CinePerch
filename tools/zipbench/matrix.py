from pathlib import Path
from tempfile import TemporaryDirectory
import sys
SQUARE = [256,320,384,448,512,640,768,896,1024,1280,1536,2048]
WIDE = [(448,256),(576,320),(672,384),(800,448),(896,512),(1024,576),(1152,640),(1280,736),(1536,864),(1920,1088),(2560,1440),(3840,2176)]
SIZES = sorted([(x,x) for x in SQUARE]+WIDE+[(h,w) for w,h in WIDE],key=lambda x:x[0]*x[1])
MODES = ['balanced','high_performance','sustained_high_performance','burst']
if __name__ == '__main__':
    sys.path.insert(0,'tools')
    import zipdepth_qnn as export
    export.dest = Path('.local/zip-matrix/src/main/assets/zipdepth')
    export.dest.mkdir(parents=True,exist_ok=True)
    with TemporaryDirectory() as folder:
        for w,h in SIZES:
            export.build(w,h,Path(folder)/'static.onnx')
            print(w,h,flush=True)
