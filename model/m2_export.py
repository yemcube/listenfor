"""Export the fine-tuned NCHW MobileNet as a builtin-only NHWC LiteRT graph."""

import json
import os
from pathlib import Path

ROOT = Path(__file__).resolve().parent
os.environ.setdefault("KERAS_HOME", str(ROOT / "data/keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np
import tensorflow as tf
import sys

sys.path.insert(0, str(ROOT))
from reference.listener_v2 import lite


def compress_weights(buf):
    """Shrink learned kernels only. Preserve all FFT, floor and comparison constants in fp32."""
    import copy
    import flatbuffers
    from ai_edge_litert import schema_py_generated as s

    model = s.ModelT.InitFromObj(s.Model.GetRootAsModel(buf, 0))
    graph = model.subgraphs[0]
    code = s.OperatorCodeT()
    code.builtinCode = code.deprecatedBuiltinCode = s.BuiltinOperator.DEQUANTIZE
    code.version = 3
    opcode = len(model.operatorCodes)
    model.operatorCodes.append(code)
    ops = []
    kernels = {
        int(op.inputs[1])
        for op in graph.operators
        if model.operatorCodes[op.opcodeIndex].builtinCode
        in (
            s.BuiltinOperator.CONV_2D,
            s.BuiltinOperator.DEPTHWISE_CONV_2D,
            s.BuiltinOperator.FULLY_CONNECTED,
        )
    }
    for index in sorted(kernels):
        tensor = graph.tensors[index]
        data = model.buffers[tensor.buffer].data
        if tensor.type != s.TensorType.FLOAT32 or data is None or len(data) < 32768:
            continue
        assert sum(t.buffer == tensor.buffer for t in graph.tensors) == 1
        half = copy.deepcopy(tensor)
        half.type = s.TensorType.FLOAT16
        half.name = tensor.name + b"_fp16"
        model.buffers[half.buffer].data = data.view("<f4").astype("<f2").view(np.uint8)
        tensor.buffer = 0
        dequant = s.OperatorT()
        dequant.opcodeIndex = opcode
        dequant.inputs = [len(graph.tensors)]
        dequant.outputs = [index]
        graph.tensors.append(half)
        ops.append(dequant)
    graph.operators = ops + graph.operators
    builder = flatbuffers.Builder(len(buf))
    builder.Finish(model.Pack(builder), file_identifier=b"TFL3")
    return bytes(builder.Output())


def mobile_network():
    d = dict(np.load(ROOT / "data/m2/mobile-tuned.npz"))

    def norm(x, name):
        vals = [
            d[name + "." + suffix] for suffix in ("running_mean", "running_var", "bias", "weight")
        ]
        return tf.nn.batch_normalization(x, *vals, variance_epsilon=1e-5)

    def dense(x, name):
        return x @ d[name + ".weight"].T + d[name + ".bias"]

    @tf.function(input_signature=[tf.TensorSpec([1, 96, 64], tf.float32, name="logmel")])
    def forward(mel):
        x = norm(mel, "bn0")[:, :, :, None]
        for i, stride in enumerate([2, 1, 2, 1, 2, 1, 2, 1, 1, 1, 1, 1, 2, 1]):
            name = "features." + str(i)
            kernel = d[name + ".0.weight"]
            if i:
                x = tf.nn.depthwise_conv2d(x, kernel.transpose(2, 3, 0, 1), [1, 1, 1, 1], "SAME")
            else:
                x = tf.nn.conv2d(x, kernel.transpose(2, 3, 1, 0), 1, "SAME")
            if stride == 2:
                x = tf.nn.avg_pool2d(x, 2, 2, "VALID")
            x = tf.nn.relu(norm(x, name + ".2"))
            if i:
                x = tf.nn.conv2d(x, d[name + ".4.weight"].transpose(2, 3, 1, 0), 1, "SAME")
                x = tf.nn.relu(norm(x, name + ".5"))
        x = tf.reduce_mean(x, axis=2)
        x = tf.reduce_mean(x, axis=1) + tf.reduce_max(x, axis=1)
        return tf.nn.softmax(dense(tf.nn.relu(dense(x, "fc1")), "head"))

    return forward


def main():
    forward = mobile_network()
    converter = tf.lite.TFLiteConverter.from_concrete_functions([forward.get_concrete_function()])
    path = ROOT / "data/m2/v2-mobile.tflite"
    path.write_bytes(compress_weights(converter.convert()))
    ref = np.load(ROOT / "data/m2/mobile-parity.npy")
    x = np.load(ROOT / "data/m2/window-train.npy", mmap_mode="r")[: len(ref)].astype("float32")
    pred = lite(path)(x)
    error = float(np.abs(ref - pred).max())
    if error > 0.01 or np.any(ref.argmax(1) != pred.argmax(1)):
        raise ValueError(f"export parity {error}")
    (ROOT / "metrics/m2-export.json").write_text(
        json.dumps(
            dict(
                windows=len(ref),
                max_abs_probability=error,
                top_class_changes=int(np.sum(ref.argmax(1) != pred.argmax(1))),
            ),
            indent=2,
        )
        + "\n"
    )


if __name__ == "__main__":
    main()
    from m2_waveform import main as export_waveform

    export_waveform()
