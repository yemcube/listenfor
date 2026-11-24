"""Build the single PCM-in LiteRT graph, including both acoustic front ends."""

from pathlib import Path
import sys
import os

ROOT = Path(__file__).resolve().parent
sys.path.insert(0, str(ROOT))
os.environ.setdefault("KERAS_HOME", str(ROOT / "data/keras"))
os.environ.setdefault("TF_CPP_MIN_LOG_LEVEL", "2")
import numpy as np
import tensorflow as tf
from m2_export import mobile_network, compress_weights
from reference.listener_v2 import LAB
from reference.listener_v2 import ART, CELL, WINDOW, HANN


def mlp(x, w):
    for i in range(2):
        x = tf.nn.relu(x @ w[f"w{i}"] + w[f"b{i}"])
    return tf.sigmoid(x @ w["w2"] + w["b2"])


def tree(x, w):
    count, width = w["feature"].shape
    ix = tf.constant(np.arange(count, dtype=np.int32) * width)
    for _ in range(4):
        obs = tf.gather(x, tf.gather(w["feature"].ravel(), ix))
        ix = tf.where(
            obs <= tf.gather(w["cut"].ravel(), ix),
            tf.gather(w["left"].ravel(), ix),
            tf.gather(w["right"].ravel(), ix),
        )
    leaves = tf.reshape(tf.gather(w["value"].ravel(), ix), (-1, 3))
    return tf.nn.softmax(tf.reduce_sum(leaves, axis=0, keepdims=True) + w["bias"])


def scalar_stats(v, mask):
    n = tf.reduce_sum(tf.cast(mask, tf.float32))
    mean = tf.reduce_sum(tf.where(mask, v, 0.0)) / tf.maximum(n, 1.0)
    var = tf.reduce_sum(tf.where(mask, tf.square(v - mean), 0.0)) / tf.maximum(n, 1.0)
    return n, mean, tf.sqrt(var)


def build_graph(mobile, personal=False):
    weights = {
        k: dict(np.load(ROOT / f"data/m2/{k}-weights.npz")) for k in ("impact", "tonal", "group")
    }
    bank = np.load(LAB / "v2-mel.npy")
    p = np.arange(6, 86, dtype=np.int32)
    time = tf.constant(p)
    gaps = tf.constant((p[None, :] - p[:, None]).astype("float32"))
    forward_pairs = gaps > 0
    admissible = (gaps >= 10) & (gaps <= 64)

    def consecutive(keep):
        rank = tf.cumsum(tf.cast(keep, tf.int32))
        return keep[:, None] & keep[None, :] & forward_pairs & (rank[None, :] - rank[:, None] == 1)

    def db(s, floor):
        return tf.math.log(tf.maximum(s, floor)) * (10.0 / np.log(10.0))

    @tf.function(input_signature=[tf.TensorSpec([WINDOW], tf.float32, name="pcm16k")])
    def forward(x):
        frames = tf.gather(x, np.arange(96)[:, None] * CELL + np.arange(512))
        spec = tf.signal.rfft(frames * HANN)
        power = tf.square(tf.abs(spec))
        mel = db(4 * (power @ bank), 1e-10)
        env = db(tf.reduce_sum(power[:, 1:90], axis=1), 1e-12)
        # The median of four dB values is the mean after removing both extrema.
        before = tf.gather(env, p[:, None] + np.arange(-6, -2))
        floor = (
            tf.reduce_sum(before, 1) - tf.reduce_min(before, 1) - tf.reduce_max(before, 1)
        ) * 0.5
        ep = tf.gather(env, p)
        keep = (
            (ep == tf.reduce_max(tf.gather(env, p[:, None] + np.arange(-4, 5)), 1))
            & (ep > tf.gather(env, p - 1))
            & (ep - floor > 2.5)
        )
        patch = tf.gather(mel[:, :48], p[:, None] + np.arange(-6, 10))
        patch = tf.reduce_mean(tf.reshape(patch, [80, 4, 4, 24, 2]), axis=[2, 4])
        shape = (
            tf.clip_by_value(patch - tf.reduce_max(patch, [1, 2], keepdims=True), -65.0, 0.0) / 20
        )
        band = tf.gather(power[:, 1:96], p)
        bass = tf.reduce_sum(band[:, :10], 1) / (tf.reduce_sum(band, 1) + 1e-12)
        flux = tf.reduce_mean(tf.nn.relu(patch[:, 1] - patch[:, 0]), 1) / 20
        decay = (ep - tf.gather(env, p + 8)) / 20
        rise = (ep - tf.gather(env, p - 5)) / 20
        pulse = tf.concat([tf.reshape(shape, [80, 96]), tf.stack([bass, flux, decay, rise], 1)], 1)
        hit = mlp(pulse, weights["impact"])[:, 0]
        single = tf.reduce_max(tf.where(keep, hit, 0.0))
        pairs = keep[:, None] & keep[None, :] & admissible & (time[None, :] >= 45)
        best = tf.sqrt(tf.reduce_max(tf.where(pairs, hit[:, None] * hit[None, :], 0.0)))
        n, mean, std = scalar_stats(gaps, consecutive(keep & (hit >= 0.5)))
        best *= tf.where((n >= 4) & (std < 0.13 * mean), 0.35, 1.0)

        frame = tf.maximum(-100.0, mel + tf.minimum(65.0, 4 - tf.reduce_max(mel)))
        pitches = tf.argmax(power[:, 6:125], 1, output_type=tf.int32) + 6
        total = tf.reduce_sum(power, 1) + 1e-12

        def power_at(bins):
            return tf.gather_nd(power, tf.stack([tf.range(96), bins], 1)) / total

        strongest = tf.gather_nd(power, tf.stack([tf.range(96), pitches], 1))
        pitches = tf.where(strongest > tf.maximum(1e-12, 1e-8 * total), pitches, 6)
        tonal_fraction = power_at(pitches)
        feats = tf.stack(
            [
                tf.cast(pitches, tf.float32) / 128,
                tonal_fraction,
                power_at(2 * pitches),
                (env - tf.reduce_max(env)) / 30,
            ],
            1,
        )
        feats = tf.reshape(feats, [6, 16, 4])
        blocks = tf.reduce_mean(tf.reshape(frame[:, :48], [6, 16, 24, 2]), [1, 3])
        periodic = tf.concat([tf.reduce_mean(feats, 1), tf.math.reduce_std(feats, 1)], 1)
        tone = tf.reshape(tf.concat([blocks / 20, periodic], 1), [1, 192])
        bell = mlp(tone, weights["tonal"])[0, 0]
        sustained = tf.reduce_max(
            tf.reduce_mean(
                tf.cast(
                    tf.gather(tonal_fraction, np.arange(24, 85)[:, None] + np.arange(12)) > 0.12,
                    tf.float32,
                ),
                1,
            )
        )

        bandmel = frame[:, :48]
        linear = tf.pow(10.0, (bandmel - tf.reduce_max(bandmel)) / 10)
        energy = db(tf.reduce_sum(linear, 1) + 1e-10, 1e-10)
        energy -= tf.reduce_max(energy)
        event_energy = tf.gather(energy, p)
        active = keep & (event_energy > -21)
        active_n = tf.reduce_sum(tf.cast(active, tf.float32))
        neighbors = consecutive(active) & admissible
        n, spacing, spread = scalar_stats(gaps, neighbors)
        first = tf.where(active_n > 0, tf.reduce_min(tf.where(active, time, 96)), 0)
        last = tf.reduce_max(tf.where(active, time, 0))
        timbre = tf.pow(10.0, tf.reduce_max(shape[:, 1:3], axis=1))
        timbre /= tf.maximum(tf.norm(timbre, axis=1, keepdims=True), 1e-8)
        sim = timbre @ tf.transpose(timbre)

        def mean_masked(v, mask):
            return scalar_stats(v, mask)[1]

        pairs_desc = tf.stack(
            [
                tf.reduce_min(tf.where(neighbors, sim, 1.0)),
                mean_masked(sim, neighbors),
                tf.reduce_max(tf.where(neighbors, sim, 0.0)),
                spacing / 48,
                spread / 20,
                mean_masked(tf.abs(event_energy[:, None] - event_energy[None, :]), neighbors) / 15,
                tf.cast(last - first, tf.float32) / 96,
            ]
        )
        seq = tf.stack(
            [
                active_n / 8,
                n / 5,
                tf.reduce_sum(tf.cast(active & (time >= 48), tf.float32)) / 5,
                tf.reduce_mean(tf.cast(energy > -12, tf.float32)),
                tf.reduce_mean(tf.cast(energy > -24, tf.float32)),
                tf.cast(first, tf.float32) / 96,
                tf.cast(last, tf.float32) / 96,
                mean_masked(bass, active),
                mean_masked(decay, active),
                mean_masked(rise, active),
            ]
        )
        e = tf.reshape(energy, [6, 16])
        tail = tf.stack(
            [
                tf.reduce_max(e, 1) / 30,
                tf.reduce_mean(e, 1) / 30,
                tf.reduce_min(e, 1) / 30,
                (tf.reduce_mean(e[:, -4:], 1) - tf.reduce_mean(e[:, :4], 1)) / 20,
            ],
            1,
        )
        group = tree(
            tf.concat(
                [
                    seq,
                    tf.where(n > 0, pairs_desc, 0.0),
                    tf.reshape(tail, [-1]),
                    tf.reshape(periodic, [-1]),
                ],
                0,
            ),
            weights["group"],
        )
        semantic = mobile(frame[None])
        if personal:
            semantic, embedding = semantic
        raw = tf.concat(
            [
                tf.reshape(tf.stack([single, best, sustained, bell]), [1, 4]),
                semantic,
                group,
            ],
            1,
        )

        if personal:
            return raw, embedding
        return raw

    return forward


def main():
    forward = build_graph(mobile_network())
    conv = tf.lite.TFLiteConverter.from_concrete_functions([forward.get_concrete_function()])
    (ART / "listener-v2.tflite").write_bytes(compress_weights(conv.convert()))


if __name__ == "__main__":
    main()
