"""Run from repo root with Python, numpy, onnx, onnxruntime. Store only graph differences."""
from pathlib import Path
import struct, tempfile, hashlib
assets = Path("app/src/main/assets")
source = Path(".local/zipdepth_fp32_opset17.onnx")
original = source.read_bytes()
if hashlib.sha256(original).hexdigest() != "0e95c8bf325efc5adbdf1b34b5cce1958670ca02d9a2042d511fcb253ef95d8f":
    raise ValueError("Expected the original FP32 ZipDepth Base opset 17 export")

def pack_weights(model):
    import numpy as np
    import onnx
    from onnx import helper, numpy_helper
    casts = []
    for tensor in model.graph.initializer:
        if tensor.data_type != onnx.TensorProto.FLOAT or len(tensor.raw_data) < 1024:
            continue
        weights = numpy_helper.to_array(tensor).astype(np.float16)
        if not np.isfinite(weights).all():
            raise ValueError(tensor.name)
        name = tensor.name
        tensor.CopyFrom(numpy_helper.from_array(weights, name + "__half"))
        casts.append(helper.make_node("Cast", [tensor.name], [name], to=onnx.TensorProto.FLOAT))
    nodes = list(model.graph.node)
    del model.graph.node[:]
    model.graph.node.extend(casts + nodes)
    onnx.checker.check_model(model)
    return model.SerializeToString()

import onnx
base = pack_weights(onnx.load_from_string(original))
dest = assets / "zipdepth"
dest.mkdir(exist_ok=True)

def build(W,H,temp):
    import onnx, onnxruntime as ort, numpy as np
    m=onnx.load_from_string(original)
    for i in list(m.graph.input)+list(m.graph.output)+list(m.graph.value_info):
        for d in i.type.tensor_type.shape.dim:
            if d.dim_param in ('batch_size','height','width'):
                d.dim_value=1 if d.dim_param=='batch_size' else (H if d.dim_param=='height' else W)
    m=onnx.shape_inference.infer_shapes(m,data_prop=True)
    o=ort.SessionOptions()
    o.graph_optimization_level=ort.GraphOptimizationLevel.ORT_ENABLE_BASIC
    o.optimized_model_filepath=str(temp)
    ort.InferenceSession(m.SerializeToString(),o,providers=['CPUExecutionProvider'])

    from onnx import helper as h, numpy_helper as nh
    m=onnx.shape_inference.infer_shapes(onnx.load(str(temp)))
    g=m.graph
    ns=list(g.node)
    w={a.name:nh.to_array(a) for a in g.initializer}
    def init(k,x):
        g.initializer.append(nh.from_array(np.array(x),k))
        return k
    def node(op,ins,out,**kw): return h.make_node(op,ins,[out],**kw)
    # Avoid HTP FP16 miscompilation of stage3.7's 1x1 channel gating convolutions.
    assert [ns[i].op_type for i in (52,54,56)] == ['MatMul','Conv','Conv']
    repl=[node('Reshape',[ns[52].output[0],init('flat',[1,192])],'fc0')]
    for i in (54,56):
        a,b=ns[i].input[1:]
        repl.append(node('MatMul',['fc0' if i==54 else 'activated',init('w'+str(i),w[a][:,:,0,0].copy().T)],'mm'+str(i)))
        repl.append(node('Add',['mm'+str(i),b],'fc'+str(i)))
        if i==54:repl.append(node('Relu',['fc54'],'activated'))
    repl.append(node('Reshape',['fc56',init('toNCHW',[1,192,1,1])],ns[56].output[0]))
    del g.node[:]
    g.node.extend(ns[:53]+repl+ns[57:])

    onnx.checker.check_model(m)

    data = pack_weights(m)
    # Each record is literal bytes followed by a range copied from the original ONNX.
    ranges = []
    for tensor in g.initializer:
        raw = tensor.raw_data
        if len(raw) < 512: continue
        src = base.find(raw)
        if src >= 0:
            ranges.append((data.index(raw), src, len(raw)))
    with (dest / f"{W}x{H}.bin").open("wb") as out:
        out.write(struct.pack(">I",len(data)) + hashlib.sha256(data).digest())
        pos = 0
        for start,src,size in sorted(ranges)+[(len(data),0,0)]:
            if start < pos: continue
            out.write(struct.pack(">III",start-pos,src,size))
            out.write(data[pos:start])
            pos = start+size

if __name__ == '__main__':
    (assets / "zipdepth.onnx").write_bytes(base)
    with tempfile.TemporaryDirectory() as folder:
        for w,h in [(256,256),(320,320),(448,256),(384,384),(448,448),(512,512),(768,768),(576,320),(672,384),(896,512)]:
            build(w,h,Path(folder)/"static.onnx")
            if w != h: build(h,w,Path(folder)/"static.onnx")
