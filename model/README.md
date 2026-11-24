# Listen For audio lab

The Android candidate, its thresholds and its input/output contract are in [artifacts](artifacts) and [CONTRACT.md](CONTRACT.md). Start with [STATUS.md](STATUS.md) for the release decision and [RESULTS.md](RESULTS.md) for all held-out results. [DATA.md](DATA.md) and [sources.csv](sources.csv) carry the recording provenance and attribution.

## Reproduce milestone 3

Start in this directory with the M2 audio, scene indexes, feature heads and validation cache from the workflow below. Run the scientific evaluation in the pinned model venv. Use a second CPython 3.11 environment with PyTorch 2.5.1, torchvision 0.20.1 and torchaudio 2.5.1 for offline teacher inference and student training. The measured CUDA build was cu124. The optional second environment and all third-party source and audio live under the ignored data directory.

~~~powershell
$py = (Resolve-Path .venv/Scripts/python.exe).Path
New-Item -Force -ItemType Directory data/m3,data/tmp,data/pip | Out-Null
$env:TEMP = (Resolve-Path data/tmp).Path
$env:TMP = $env:TEMP
$env:PIP_CACHE_DIR = (Resolve-Path data/pip).Path
$env:OPENBLAS_NUM_THREADS = '1'
$env:OMP_NUM_THREADS = '2'
py -3.11 -m venv data/m3/torch-env
$gpu = (Resolve-Path data/m3/torch-env/Scripts/python.exe).Path
& $gpu -m pip install torch==2.5.1 torchvision==0.20.1 torchaudio==2.5.1 --index-url https://download.pytorch.org/whl/cu124
& $gpu -m pip install numpy==1.26.4 scipy==1.13.1 soundfile requests torchlibrosa==0.1.0 librosa==0.10.2.post1 numba==0.61.2
git clone https://github.com/fschmid56/EfficientAT data/m3/EfficientAT
git -C data/m3/EfficientAT checkout a425fdce92572e602a1d5634799bd9f1f2efa806
git clone https://github.com/qiuqiangkong/audioset_tagging_cnn data/m3/PANNs
git -C data/m3/PANNs checkout d2f4b8c18eab44737fcc0de1248ae21eb43f6aa4
& $py m3_acquire.py
& $gpu m3_teachers.py mn20_as mn10_as dymn10_as MobileNetV2 Cnn14 YAMNet
& $gpu m3_teachers.py --tile10 mn10_as dymn10_as mn20_as MobileNetV2 Cnn14
& $py m3_audit.py
& $py m3_student.py prepare
& $gpu m3_student.py fit
& $py m3_export.py --compact
& $py m3_evaluate.py val --compact
& $py m3_evaluate.py test --compact
& $py m3_select.py
& $py m3_export.py
& $py m3_evaluate.py val
& $py m3_evaluate.py test
& $py m3_evaluate.py ablations
& $py m3_personal.py
& $py m3_external.py
& $py m3_external.py --baselines
& $py m3_verify.py
& $py m3_report.py
~~~

The compact graph lives in the research cache. The final export writes the hybrid v3 artifact. Each inclusive operating point is frozen from validation before the test pass. The evaluator resumes complete inference shards keyed by the graph digest. Set M3_WORKERS to limit the number of separate single-thread interpreters. The personal and external evaluations consume frozen settings. Inspect data/real/ separately for newly arrived owner recordings before interpreting public test results. [Profile commands and fixture](CONTRACT.md) · [M3 source audit](m3-door-audit.csv) · [Trial-level results](metrics/m3-test.csv)

## Reproduce milestone 2

The v2 waveform model, reference and evaluation are independent of the app. The M1 contract and reproducibility instructions follow below. Use 64-bit CPython 3.11 and the pinned lab dependencies. In the commands below `$py` points to the model venv. Initialize writable caches under this directory with the M1 setup block. The one additional training dependency is PyTorch 2.5.1. The measured run used the CUDA 12.4 build with an RTX 4060 Ti. CPU training is supported.

~~~powershell
$py = (Resolve-Path .venv/Scripts/python.exe).Path
$env:OPENBLAS_NUM_THREADS = '1'
$env:OMP_NUM_THREADS = '2'
$env:TEMP = (Resolve-Path data/tmp).Path
$env:TMP = $env:TEMP
& $py -I -m pip --cache-dir data/pip install torch==2.5.1 --index-url https://download.pytorch.org/whl/cu124
& $py -I acquire.py
& $py -I field_data.py
& $py -I dataset.py
& $py -I m2_diagnose.py
& $py -I m2_calibration.py
& $py -I m2_sources.py
& $py -I m2_catalog.py
& $py -I m2_kaggle.py
& $py -I m2_tv.py
& $py -I m2_scenes.py train val test
& $py -I m2_mobile.py unpack
& $py -I m2_train.py prepare
& $py -I m2_train.py fit
& $py -I m2_mobile.py train
& $py -I m2_export.py
& $py -I m2_evaluate.py val
& $py -I m2_evaluate.py test
& $py -I m2_compare.py val
& $py -I m2_compare.py
& $py -I m2_verify.py
& $py -I m2_report.py
~~~

The source locks reproduce the acquired recordings directly. The Kaggle lock addresses members of the official archives. The CHiME download is about 4.2 GB, and the Kaggle archives needed for a fresh run can require several additional GB. The M1 baseline and conformance fixture are checked in. The M2 validation step freezes operating points and path selection. The test step reads them without fitting. Only the single PCM-input graph and its v2 settings are needed at inference.

~~~powershell
& $py -I reference/stream_detect.py reference/conformance.wav --version 2
& $py -I reference/stream_detect.py reference/conformance-v2-alerts.wav --version 2
~~~

## Reproduce milestone 1 on Windows

Run the following PowerShell commands from this directory using 64-bit CPython 3.11. The measured machine has an Intel i9-12900KS (24 logical processors), 31.8 GiB of RAM, an RTX 4060 Ti with 16 GiB VRAM and 125.7 GiB initially free on E:. Training and inference used the CPU. The commands keep the venv, caches, audio and archives under this directory.

~~~powershell
Set-Location 'E:\Software\Projects\ListenFor\model'
New-Item -ItemType Directory -Force data/tmp,data/pip,data/keras,data/matplotlib | Out-Null
$env:TEMP = (Resolve-Path data/tmp).Path
$env:TMP = $env:TEMP
$env:KERAS_HOME = (Resolve-Path data/keras).Path
$env:MPLCONFIGDIR = (Resolve-Path data/matplotlib).Path
$env:TF_ENABLE_ONEDNN_OPTS = '1'
py -3.11 -I -m venv .venv
$py = (Resolve-Path .venv/Scripts/python.exe).Path
& $py -I -m pip --cache-dir data/pip install -r requirements.txt
& $py -I -m pip check
~~~

All commands below run the local source in isolated mode. The acquisition code reads metadata and WAVs from a fixed revision and checks the committed per-clip hashes. It never imports a dataset's remote loading script. DEMAND ZIPs stay in their individual source folders. The model and source ledger can be used independently of the ignored data cache.

~~~powershell
& $py -I acquire.py
& $py -I field_data.py
& $py -I dataset.py
& $py -I features.py
& $py -I train.py
& $py -I export.py
& $py -I compact.py train
& $py -I context_head.py prepare
& $py -I context_head.py train
& $py -I export.py --context
~~~

The dataset build creates deterministic 16 kHz PCM16 scenes and an index with recording IDs, foreground first-impact times and background/RIR IDs. It asserts that source IDs, uploader IDs and byte-identical recordings are disjoint across splits. The augmentations include a dry/wet mix with a measured room response, low-pass transmission and a resonant wood-band filter, absolute level loss, active-foreground SNR mixing, phone-band filtering, gain variation and clipping. The precise seeded distributions are in [dataset.py](dataset.py).

The B0 raw and gain-matched baselines use the published int8 YAMNet. B1 trains a regularized 3-way linear head on its 1,024 frozen features. B2 trains a compact CNN from scratch, including unaltered positive timing and stitched training negatives, and exports fp32 and fp16 versions. The contextual head adds the difference from earlier embeddings and learns on additional original-timing mixtures and continuous negative tracks. Both heads share one runtime backbone in the selected export.

~~~powershell
& $py -I compact.py val
& $py -I context_head.py val
& $py -I impact_cache.py val
& $py -I replay.py val
& $py -I evaluate.py val
& $py -I select_model.py
~~~

The selection command reads validation metrics only. It writes the deployment manifest and the three sensitivity settings. Keep these files fixed for held-out scoring. Validation was also used to compare transient-pair similarity, low-band content, attack/decay, recent-score contrast and head fusion. The final coefficients are explicit in the reference. The exploratory single-head pair grid can be repeated with `& $py -I tune_impacts.py`. Its output is a lab comparison and does not drive the selected detector.

~~~powershell
& $py -I compact.py test
& $py -I context_head.py test
& $py -I impact_cache.py test
& $py -I replay.py test
& $py -I evaluate.py test
& $py -I intact.py
& $py -I verify.py
& $py -I audit_alerts.py
& $py -I conformance.py
& $py -I report.py
~~~

The replay step checks the exported head against its fitted weights. Test scoring uses the actual TFLite outputs, full streaming windows and the same decision semantics as the Android contract. Verification times the selected graph after warm-up and runs the standalone detector on positive and continuous-negative WAVs. Stochastic fits use fixed seeds. Numerical results can vary with CPU kernels and package builds. The committed binaries, thresholds, source hashes and measurement ledgers identify this run.

## Run the detector

~~~powershell
& $py -I reference/stream_detect.py reference/conformance.wav --sensitivity Balanced
~~~

Supply a mono 16 kHz WAV. Each alert is one JSON line with label, exclusive end sample, seconds and final decision score. A stream with no events produces no lines. The fixture and frame-level conformance trace are described in [CONTRACT.md](CONTRACT.md).
