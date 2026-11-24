"""Export the distilled net, shared acoustic stages and personalization embedding."""

from pathlib import Path
import json
import sys
import numpy as np
from m2_waveform import tf, build_graph, ART, compress_weights
from m2_export import mobile_network

ROOT = Path(__file__).resolve().parent
LAB = ROOT / "data/m3"


def unit(x):
    return tf.math.l2_normalize(x, axis=-1, epsilon=1e-12)


def student(hybrid=False):
    w = dict(np.load(LAB / "student.npz"))
    legacy = mobile_network() if hybrid else None
    if hybrid:
        alpha = np.array(json.loads((LAB / "fusion.json").read_text()), np.float32)

    def forward(mel):
        x = (mel[:, :, :, None] + 35) / 20
        for i in range(4):
            # PyTorch uses symmetric one-cell padding on even spatial dimensions.
            x = tf.pad(x, [[0, 0], [1, 1], [1, 1], [0, 0]])
            x = tf.nn.relu(tf.nn.conv2d(x, w[f"k{i}"], 2, "VALID") + w[f"b{i}"])
        h = tf.concat([tf.reduce_mean(x, 1), tf.reduce_max(x, 1)], 2)
        z = tf.reshape(tf.transpose(h, [0, 2, 1]), [-1, 512]) @ w["z"] + w["zb"]
        scores = tf.nn.softmax(tf.nn.relu(z) @ w["head"] + w["headb"])
        if hybrid:
            prior = legacy(mel)
            if alpha[0] == alpha[1]:
                scores = (1 - alpha[0]) * scores + alpha[0] * prior
            else:
                classes = (1 - alpha) * scores[:, :2] + alpha * prior[:, :2]
                scores = tf.concat([classes, 1 - tf.reduce_max(classes, axis=1, keepdims=True)], 1)
        # The peak spectrum carries door-specific pitch; subtract mean-band level
        # to suppress broad energy changes. Both halves have defined silence behavior.
        peak = tf.reduce_max(mel, axis=1)
        peak = peak - tf.reduce_max(peak, axis=1, keepdims=True)
        fp = tf.where(
            tf.reduce_min(peak, axis=1, keepdims=True) < -0.01,
            unit(peak - tf.reduce_mean(peak, axis=1, keepdims=True)),
            tf.zeros_like(peak),
        )
        return scores, unit(tf.concat([0.65 * unit(z), fp], 1))

    return forward


if __name__ == "__main__":
    net = student()
    mel = np.load(LAB / "train-mel.npy", mmap_mode="r")[:16].astype("float32")
    err = abs(net(tf.constant(mel))[0].numpy() - np.load(LAB / "student-parity.npy")).max()
    assert err < 0.001, err
    compact = "--compact" in sys.argv
    graph = build_graph(student(hybrid=not compact), personal=True)
    converter = tf.lite.TFLiteConverter.from_concrete_functions([graph.get_concrete_function()])
    path = LAB / "compact.tflite" if compact else ART / "listener-v3.tflite"
    path.write_bytes(compress_weights(converter.convert()))
    print("Student probability parity", err)
