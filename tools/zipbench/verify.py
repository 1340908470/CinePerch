"""Verify every patch without executing a model on the host."""
import hashlib,struct
from pathlib import Path
import onnx
from matrix import SIZES
base=Path('app/src/main/assets/zipdepth.onnx').read_bytes()
for w,h in SIZES:
    file=Path('.local/zip-matrix/src/main/assets/zipdepth')/f'{w}x{h}.bin'
    with file.open('rb') as fp:
        n=struct.unpack('>I',fp.read(4))[0]
        digest=fp.read(32)
        data=bytearray()
        while len(data)<n:
            literal,start,size=struct.unpack('>III',fp.read(12))
            data.extend(fp.read(literal))
            data.extend(base[start:start+size])
        assert len(data)==n and not fp.read() and hashlib.sha256(data).digest()==digest
    model=onnx.load_from_string(bytes(data))
    onnx.checker.check_model(model)
    for tensor in (model.graph.input[0],model.graph.output[0]):
        assert [x.dim_value for x in tensor.type.tensor_type.shape.dim][-2:]==[h,w]
print('Verified',len(SIZES),'static graphs, dimensions and SHA-256')
