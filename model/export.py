"""Expose frozen outputs for lab use and compile the fitted softmax into one flatbuffer."""

from pathlib import Path

import flatbuffers
import numpy as np
from ai_edge_litert import schema_py_generated as s

ROOT = Path(__file__).resolve().parent


def backbone():
    buf = (ROOT / "data/sources/yamnet.tflite").read_bytes()
    m = s.ModelT.InitFromObj(s.Model.GetRootAsModel(buf, 0))
    m.metadata = None
    m.signatureDefs = None
    m.description = b"Listen For M1. Adapted from Google YAMNet."
    assert m.subgraphs[0].tensors[115].name.endswith(b"reduce_mean")
    return m


def save(m, path):
    b = flatbuffers.Builder(2**22)
    b.Finish(m.Pack(b), file_identifier=b"TFL3")
    path.write_bytes(b.Output())


def feature_graph():
    m = backbone()
    m.subgraphs[0].outputs = [120, 115]
    save(m, ROOT / "data/features.tflite")


def export(context=False):
    m = backbone()
    g = m.subgraphs[0]
    weights = np.load(ROOT / "data" / ("context-weights.npz" if context else "head.npz"))
    # Original AudioSet classifier is the last three operators. Drop its data.
    cut = next(i for i, op in enumerate(g.operators) if 115 in op.inputs and 118 in op.outputs)
    g.operators = g.operators[:cut]
    for t in g.tensors[116:]:
        if t.buffer:
            m.buffers[t.buffer].data = None
    g.tensors = g.tensors[:116]

    def tensor(name, shape, values=None):
        t = s.TensorT()
        t.name = name.encode()
        t.type = s.TensorType.FLOAT32
        t.shape = shape
        if values is not None:
            buf = s.BufferT()
            buf.data = np.asarray(values, dtype="<f4").ravel().view(np.uint8)
            t.buffer = len(m.buffers)
            m.buffers.append(buf)
        g.tensors.append(t)
        return len(g.tensors) - 1

    def op(code, inputs, output, options=None):
        # Add v1 opcodes explicitly. Source FC uses a quantized operator version.
        c = s.OperatorCodeT()
        c.builtinCode = c.deprecatedBuiltinCode = code
        c.version = 1
        obj = s.OperatorT()
        obj.opcodeIndex = len(m.operatorCodes)
        m.operatorCodes.append(c)
        obj.inputs, obj.outputs = inputs, [output]
        if options:
            obj.builtinOptionsType = getattr(s.BuiltinOptions, type(options).__name__[:-1])
            obj.builtinOptions = options
        g.operators.append(obj)

    emb = tensor("embedding", [1, 1, 1, 1024])
    op(s.BuiltinOperator.DEQUANTIZE, [115], emb)
    if context:
        shape = [1, 1, 1, 1024]
        bg = tensor("background_embedding", shape)
        g.inputs = [0, bg]
        difference = tensor("foreground_difference", shape)
        op(s.BuiltinOperator.SUB, [emb, bg], difference, s.SubOptionsT())
        joined = tensor("embedding_and_difference", [1, 1, 1, 2048])
        concat = s.ConcatenationOptionsT()
        concat.axis = 3
        op(s.BuiltinOperator.CONCATENATION, [emb, difference], joined, concat)
        w1 = tensor("context_weights", [96, 2048], weights["w"].T)
        b1 = tensor("context_bias", [96], weights["b"])
        hidden = tensor("context_hidden", [1, 96])
        fc = s.FullyConnectedOptionsT()
        fc.fusedActivationFunction = s.ActivationFunctionType.RELU
        op(s.BuiltinOperator.FULLY_CONNECTED, [joined, w1, b1], hidden, fc)
        w = tensor("head_weights", [3, 96], weights["w2"].T)
        b = tensor("head_bias", [3], weights["b2"])
    else:
        hidden = emb
        w = tensor("head_weights", [3, 1024], weights["coef"])
        b = tensor("head_bias", [3], weights["bias"])
    logits = tensor("logits", [1, 3])
    op(s.BuiltinOperator.FULLY_CONNECTED, [hidden, w, b], logits, s.FullyConnectedOptionsT())
    out = tensor("scores", [1, 3])
    soft = s.SoftmaxOptionsT()
    soft.beta = 1.0
    op(s.BuiltinOperator.SOFTMAX, [logits], out, soft)
    g.outputs = [out, emb] if context else [out]
    if context:
        simple = np.load(ROOT / "data/head.npz")
        sw = tensor("single_window_weights", [3, 1024], simple["coef"])
        sb = tensor("single_window_bias", [3], simple["bias"])
        sl = tensor("single_window_logits", [1, 3])
        op(s.BuiltinOperator.FULLY_CONNECTED, [emb, sw, sb], sl, s.FullyConnectedOptionsT())
        so = tensor("single_window_scores", [1, 3])
        op(s.BuiltinOperator.SOFTMAX, [sl], so, soft)
        g.outputs.append(so)
    save(m, ROOT / "artifacts" / ("context.tflite" if context else "listen_for.tflite"))


if __name__ == "__main__":
    import sys

    export(context="--context" in sys.argv)
