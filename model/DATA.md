# M3 benchmark, weights and attribution

M3 trains only on the M2 training partition. Each household window belongs to a training source with an already locked CC0 or CC BY recording. Of 36,529 noisy or dry training windows, 9,414 household windows receive only soft teacher supervision. The trainer ignores their hard labels. The remaining windows include simulated room paths and noise, clean original timing, and supervised background. EfficientAT MN20 supplies all 527 temperature-softened class targets from the strongest two-second clean excerpt for each of 1,806 training recordings. Mixed-door schedules and background-only pieces of a positive scene receive hard labels alone. The external collections below supply zero weight updates, generic calibration examples or global profile thresholds. Public pretrained taggers can have undocumented overlap with public internet recordings.

### Door benchmark

The audit covers every M2 held-out positive. Include a recorded human knock on a door panel or an installed residential visitor bell, including a genuine mechanical buzzer, damaged bell or unusual installed chime. Exclude uncertain surfaces, foley substitutions, tool impacts, mixed actions that make the selected segment uncertain, and derivative pitch, length or distance edits. The strict programmed subset also requires every scheduled impact to originate in the audited recording. A genuine recording with hits borrowed from another source remains eligible for source-level review. Seven M2 schedules have multiple donors. Six of these otherwise pass review.

| Label | Old recordings | Failed source audit | Accepted sources | Single-source curated schedules |
|---|---:|---:|---:|---:|
| Knock | 32 | 9 | 23 | 17 |
| Doorbell | 46 | 23 | 23 | 23 |

The ledger links each Freesound recording and stores the title, tags, uploader, reason, SHA-256 of the description, donor IDs, selected offsets and acoustic measurements. Human-readable source descriptions remain in the original metadata cache. Crest factor and dominant-bin power fraction describe the selected signal. Separate pretrained MN20 and DyMN10 scans score two-second source segments at one-second strides including the end. The ledger flags agreement below 0.10 and records the best segment and rank for each. These flags prompt review. They never disqualify a documented installation by score. This preserves difficult mechanical bells. The independent-source claim depends on uploader descriptions, and the review does not establish the identity of every physical door by listening or field inspection. [Audit decisions](m3-door-audit.csv) · [Audit implementation](m3_audit.py)

### External research evaluation

* Karol J. Piczak's **ESC-50** contributes the four complete categories door_wood_knock, footsteps, clock_tick and mouse_click, 40 excerpts each. The collection license is CC BY-NC 3.0. The published attribution file resolves recording IDs, original creators and individual licenses. The independent slice removes training/validation recording IDs, training/validation uploaders and unresolved uploaders. It retains 14 knocks, 14 footsteps, 25 clocks and 22 mouse clicks. The remainder is marked separately. Lettered excerpts from one Freesound source can share a performance. [Publisher and attribution](https://github.com/karolpiczak/ESC-50/tree/33c8ce9eb2cf0b1c2f8bcf322eb349b6be34dbb6)
* Javier Naranjo-Alcazar, Sergi Perez-Castanos, Pedro Zuccarello, Maximo Cobos and Jose J. Lopez's **Visualfy** release is CC BY 4.0. The archive contains 960 pattern recordings and 400 unwanted recordings. The pattern IDs identify repeatable alarms and do not map each ID to a visitor bell. M3 reports them as an auxiliary identity task. For each of 24 IDs, enroll the first one or three sorted takes and query takes 4–40 for both conditions. The unwanted categories form ten independent negative streams. All audio stays in the evaluation cache. [Publisher and license](https://zenodo.org/records/3689288) · [Authors' description of classes](https://arxiv.org/abs/2002.11561)
* **AID** provides additional anechoic household interferers. Use the RHODE_NT1 microphone only, excluding unidentified “misc” sounds, so three microphones on one excitation do not triple the denominator. The Zenodo record lists CC BY 4.0, while the archive's LICENSE specifies CC BY-NC-SA 4.0. Apply the more restrictive archive terms for this noncommercial research comparison. Redistribute no audio or derived recordings. [AID publisher record](https://zenodo.org/records/6974033)
* CHiME-Home, DEMAND and the frozen household reels retain the M2 roles and attributions below. The global false-alert benchmark uses the identical 5.33 hours across releases. External short-clip exposure is reported separately. [External members and hashes](m3-external.csv) · [Stream results](metrics/m3-external-events.csv)

### Tagger and release rights

| Model | Terms and use |
|---|---|
| EfficientAT MN10, DyMN10 and MN20 | Florian Schmid's official GitHub project and release assets, repository MIT license. No separate checkpoint license is stated. M3 probes all three, and distills MN20 outputs into the student. Retain the MIT notice. [Official release](https://github.com/fschmid56/EfficientAT/releases/tag/v0.0.1) · [License](artifacts/LICENSE-EFFICIENTAT.txt) |
| PANNs CNN14 and MobileNetV2 | Qiuqiang Kong and coauthors, CC BY 4.0 on the Zenodo weights. Original 32 kHz / 64 mel frontend for zero-shot probing. V3 also includes the previously adapted MobileNetV1. [Weight license](https://zenodo.org/records/3987831) · [Attribution](artifacts/NOTICE.txt) |
| Google YAMNet | Apache 2.0 classification LiteRT model. Use the embedded 521-class label map. [Official model](https://www.kaggle.com/models/google/yamnet/tfLite/classification-tflite/1) · [License](artifacts/LICENSE-YAMNET.txt) |

Personal door tests use the 12 separate lever-bell recordings in the same 1890 house and the four numbered door-knock WAVs by mark646. The latter are a same-door proxy from one recording series. Physical device identity is inferred from the series. No edited pitch variants, donated hits or copies of a query waveform enter its enrollment. The feedback experiment treats alerts in separate validation negative streams as simulated wrong-alert responses. No owner response or owner recording enters these figures.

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
