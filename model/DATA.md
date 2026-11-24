# M2 audio, model rights and attribution

M2 joins on Freesound recording ID before assigning any role. A deterministic uploader partition applies across collections and roles. The lab checks case-folded uploader names, recording IDs and byte hashes across all three splits. Every hit donor, background and room response comes from the same split as the event. An identified remix of a recording in the collection was excluded. Similar takes and undocumented derivatives are still possible.

| Partition | Eligible recordings | Uploaders | Knock clips / uploaders | Visitor bell clips / uploaders | Auxiliary wood clips |
|---|---:|---:|---:|---:|---:|
| Training | 1,809 | 758 | 159 / 88 | 44 / 30 | 34 |
| Validation | 722 | 266 | 147 / 33 | 18 / 17 | 20 |
| Test | 828 | 339 | 32 / 25 | 46 / 15 | 9 |

The four locks contain 3,365 unique recording rows before six exclusions. Main test recall gives each source one vote per condition. Some recordings share a door or an uploader. In particular, several mechanical pull-bell takes come from one old house. The M1 replay retains its original labels and schedules for a like-for-like comparison.

### Acquisition and credits

- **FSD50K and FSDKaggle.** M2 scanned both FSD50K pools and the FSDKaggle2018 train/scoring and FSDKaggle2019 curated train/test release metadata. The expansion accepts CC0 or CC BY audio, matches titles, tags and descriptions, and samples additional negative material by category. The 2019 noisy Flickr set was excluded. Per-clip titles, authors, licenses, source links and hashes accompany all acquired clips. The archive-member lock retains the license family as published when Kaggle omits the CC BY version. The supplemental metadata index supplied uploader names and descriptions. No LAION audio was used. [M1 lock](sources.csv) · [1,240 additional recordings](sources-m2.csv) · [22 additional original Kaggle members](sources-m2-kaggle.csv) · [2018 release](https://zenodo.org/records/2552860) · [2019 release](https://zenodo.org/records/3612637) · [Metadata index](https://huggingface.co/datasets/gijs/audio-datasets/tree/cf2b5b79efac903d72c606e60724656a3356cba2/Freesound)
- **IEEE DCASE 2016 Task 2.** All 220 isolated Nantes training recordings by Grégoire Lafay, IRCCyN, are CC BY 3.0. The entire recording collection stays in training. It contributes knocks, slams, drawers, phone rings, keyboard, speech and other office sounds. No challenge mixtures enter validation or test. [Recording lock](sources-m2-catalog.csv) · [Publisher, license and archive](https://archive.org/details/dcase2016_task2_train_dev)
- **Coverage limits.** Generic “Knock” and “Chime” tags alone do not identify a visitor at a door. Review of uploader descriptions corrected aircraft, fridge, shop-entry and bicycle bells, placed ambiguous source mixtures outside the target classes, and separated musical and tool impacts from wood donors. The 134 additional Openverse search candidates had no downloadable previews in this run. They contributed zero audio. Coverage is bounded by source availability and attributable labels. [Review decisions](m2-label-review.csv) · [Role selection](m2_scenes.py)
- **CHiME-Home.** Peter Foster, Siddharth Sigtia, Sacha Krstulović, Jon Barker and Mark D. Plumbley. CC BY-NC-SA 3.0, evaluation only. Every 16 kHz four-second chunk with a majority TV/video-game tag and without percussion, other foreground, broadband noise or uncertainty was included. This yielded 2,323 chunks from 52 source segments in one living room. Chunks are joined in source-time order within segment. Each contributes time once. The tags describe the scene and do not certify the absence of every visitor. The ten minutes of continuous DEMAND kitchen/living-room audio remain evaluation only. No home or challenge audio with non-commercial terms entered fitting, thresholds, or exported parameters. [CHiME-Home archive](https://archive.org/details/chime-home) · [Tag definitions](https://dcase.community/challenge2016/task-audio-tagging)
- **PANNs MobileNetV1.** Qiuqiang Kong, Yin Cao, Turab Iqbal, Yuxuan Wang, Wenwu Wang and Mark D. Plumbley published the pretrained weights under **CC BY 4.0**. The license permits redistribution and adaptation, including commercial use, with attribution and notice of changes. M2 adapts the AudioSet-trained model to 16 kHz input, fine-tunes the last separable convolution block and dense projection, and replaces its 527-way output. The upstream checkpoint MD5 is `a419303e1c88aa1b9d2ac3811563d371`. The upstream AudioSet recordings come from YouTube. This project used the published weights and acquired no YouTube audio. [Weight release](https://zenodo.org/records/3987831) · [License](artifacts/LICENSE-PANNS.txt) · [Publication](https://arxiv.org/abs/1912.10211)

### Signal generation

Programmed knock sequences use two to five **distinct extracted attacks**, preferably from the same door. A short source receives additional hits from other recordings in its partition. Of 32 test schedules, seven required such a donor. The test ledger contains no repeated source-and-offset pair within a sequence. Training can substitute one auxiliary wood attack into a group of at least three. Each hit has independent strength and the gaps vary around a sampled tempo. Original-timing tests retain the source recording. Bells use recorded chime excerpts, training-only speed changes and 176 training-only synthetic decaying modal chimes. No synthetic pitched chime enters reported bell recall.

SNR is set after room and phone-band filters. The RMS comparison uses foreground and background at the same receiving samples, the first 50 ms of each scheduled hit or the first 500 ms of the cropped bell. A common anti-clipping gain preserves the ratio before PCM16 quantization. Original-timing mixtures use an active-foreground mask because their individual onsets have no human annotations. The 20 dB reference loss and separate fixed-background loss sweep are scenario parameters. Absolute microphone SPL and a specific two-room path require a field measurement. [Generator](m2_scenes.py)

The v2 positive integration fixture joins two original CC0 validation recordings, resampled to mono 16 kHz and separated by silence. The sources are “Knocking on wooden door” by grizzlypwn and “Bell2.wav” by pac007. The fixture exercises Android event delivery and is excluded from the held-out test. [Knock recording](https://freesound.org/s/347944/) · [Bell recording](https://freesound.org/s/331569/) · [Fixture credits and events](reference/conformance-v2.json)

## M1 audio sources, licenses and attribution

The per-recording attribution and download lock is [sources.csv](sources.csv). Each row gives the Freesound ID, uploader, original title, license URI, original sound page, immutable mirror URL, SHA-256, split and role. Retain this ledger with distributed model credits.

| Source | Rights and use |
|---|---|
| FSD50K curated by Eduardo Fonseca, Xavier Favory, Jordi Pons, Frederic Font and Xavier Serra | Collection and annotations under CC BY 4.0. The selection contains 1,030 CC0 1.0 and 853 CC BY 3.0 recordings. Individual terms and credits are in the ledger. [Original release](https://zenodo.org/records/4060432) · [Collection license](https://creativecommons.org/licenses/by/4.0/) · [Revision-pinned mirror](https://huggingface.co/datasets/Fhrozen/FSD50k/tree/ccf1acaff12f3f4a4c10052dddafbb6d22152c9b) |
| FSD50K room responses | Seven real clap measurements from jorickhoofd (staircase, basement, living room, training), Ligidium (two shower configurations, validation), and AlienXXX (two hotel-room measurements, test). File IDs and licenses appear in the same ledger. Clap excitation colors the response and is an approximation to a swept measurement. |
| DEMAND, Joachim Thiemann, Nobutaka Ito and Emmanuel Vincent | CC BY-SA 3.0 Unported. Test only. Channel 1 of DKITCHEN and DLIVING, 16 kHz, five minutes each. Only one channel per physical session contributes time. No DEMAND data entered fitting, augmentation or calibration. Downloaded audio stays under the ignored data directory. [Original record and license](https://zenodo.org/records/1227121) |
| Google YAMNet classification TFLite v1 | Apache 2.0 published weights. B0 uses its original scores. B1 retains the frozen quantized backbone and replaces the AudioSet classifier with a locally fitted head. The upstream weights were pretrained on AudioSet, which uses YouTube recordings. This lab downloaded no AudioSet or YouTube audio. B2 is trained from scratch. [Google model card](https://www.kaggle.com/models/google/yamnet/tfLite/classification-tflite/1?tfhub-redirect=true) · [Apache license copy](artifacts/LICENSE-YAMNET.txt) |

## Selection and transformations

The allowlist checks each uploader-specified license before sampling. CC BY-NC, Sampling+, other unrecognized licenses and sources identified as YouTube-derived in the selected metadata are excluded. ESC-50, YouTube clips, MUSAN and OpenSLR data are unused. License strings record the release metadata. They do not independently establish the provenance of every sound embedded in a recording.

Source roles come from weak FSD50K labels, titles and tags. A knock needs the Knock class and door-related text. Table and desk knocks go into negatives. Doorbells include mechanical and electronic variants. Confusers include footsteps, drawers and cupboards, taps, keyboard, clock, cutlery, hammer, music, speech, running water, bells and phone sounds. The phone stratum includes handling, button, vibration and ringtone examples. Low-passed speech/music and door closures stand in for playback and doors in adjacent rooms. There is no verified set of a particular neighbor's knocks, phone models in hand, or TV shows playing through a real wall.

Audio is downmixed, resampled, cropped and mixed. Knock trials include sequences made from a recorded attack. Other tests retain the full recording. Room-response convolution, filtering, attenuation, additive negative audio, time-varying gain and clipping simulate transmission and the receiving mic. Processed WAVs are local lab data.

## Split and coverage

| Split | Source files | Uploaders | Knock clips / uploaders | Bell clips / uploaders | Negative clips / original minutes | RIR files |
|---|---:|---:|---:|---:|---:|---:|
| Training | 843 | 476 | 135 / 85 | 45 / 31 | 660 / 84.8 | 3 |
| Validation | 468 | 195 | 146 / 32 | 18 / 16 | 302 / 38.5 | 2 |
| Test | 572 | 271 | 32 / 25 | 48 / 17 | 490 / 65.8 | 2 |

Every FSD50K uploader, file ID and exact file hash belongs to one split across *all* roles. The room-response uploaders have fixed assignments. The other uploaders use a stable hash. The lab repartitions the upstream development and evaluation pools. Every background and response mixed into a positive belongs to its split. The validation reel uses one stitched hour. The test reels use two stitched hours, cycling through the available clips with new gains, joins and filtering. Variants of a positive recording also share its source. These durations and trial counts measure exposure and include repeated material.

The small conformance WAV shipped with the reference combines four CC0 recordings. The originals are “Tür klopfen 02.WAV” by mark646 (209222), “bel.wav” by escortmarius (138037), “bel1.aif” by eliasheuninck (2539), and “Mouse Click” by Sillyslimeball (333575). They were cropped, mixed, filtered and concatenated with silence. [Credits and per-clip links](reference/conformance.json)
