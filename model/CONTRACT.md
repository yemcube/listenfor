# V5.2 door cues and visits

Use the v5.1 acoustic clock, trainer, motion veto and rounded scores below. Full alert cuts retain their development values. Compare inclusively. For a new profile the soft cuts are 0.5799045562744141 for knock, 0.6163527965545654 for tone and 0.9969870448112488 for generic knock. Single mode uses its full cut for both lines.

Merge armed door routes on the exclusive sample clock. A simultaneous full crossing wins, then prefer a taught route. A fresh event requires 32,000 samples without any qualifying crossing. A full crossing can upgrade an ongoing soft event immediately. A fresh soft event within 960,000 samples inclusive of the pending cue escalates. A full alert consumes the pending cue and suppresses repeats until the sound clears. Turning heads-up off removes soft crossings from this state. Reset on capture discontinuity. Generic v2 bell alerts can enter as full crossings. Heads-up plays a quiet media tick and offers playback of five seconds from RAM. Full alerts use the selected strength and focus behavior.

For labelled spot calibration take the strongest negative peak N and weakest target peak P. Exclude flagged or ambiguous prompts and analyzer enrollment support. Require both classes and N < P. Propose soft = N + 0.25(P−N) and full = N + 0.5(P−N). Replay the continuous clock for this profile. Accept only if every target has a full alert and every negative stays quiet. Otherwise keep both prior cuts. Bind the cuts and spot to the exact enrollment. The deterministic trainer records seed zero. Shared classifier weights come from the signature-head asset. Optional CFAR changes the full cut prospectively and caps the soft cut at that line.

The development budget permits three refractory-separated crossings per profile in 3.126 hours. Choose the lowest eligible tail cut bounded above by its frozen full cut. The transferable cut takes the worst licensed selection enrollment. Repeat-window candidates were 20, 30, 45 and 60 seconds. The longest produced 33,362 timely full development visits versus 33,356 at 45 seconds on the same visits. [Frozen cuts](artifacts/v5_2-policy.json) · [Streaming reference](reference/v5_2/detector.py) · [Spot calibration](reference/v5_2/calibration.py)

# V5.1 experimental detector and room adaptation

V5.1 returns a generic knock stream and one stream per taught profile. A taught knock normally requires two matching impacts. Single mode is an explicit enrollment setting with its own cut. The development-selected tonal route combines the v4 pitch landmarks with a signed-waveform match. The phone needs two small JSON assets. The large teachers and development recordings are research inputs. [Policy](artifacts/v5_1-policy.json) · [Transient classifier](artifacts/v5_1-signature-head.json) · [Streaming reference](reference/v5_1/detector.py) · [Kotlin](reference/v5_1/kotlin/)

### Capture clock and acoustic candidates

Use mono signed PCM16 divided by 32768, 16,000 samples/s, binary64 feature arithmetic and a symmetric 512-sample Hann window. Frame h starts at 160h and ends at exclusive sample 512+160h. Preserve overlap, the adaptation floor and the absolute capture clock across pushes. The reference accepts multiples of 160 samples and one optional final partial cell. Reset stream history on a real discontinuity or route change. Use 64-bit sample times in the Kotlin integration.

1. Use squared magnitude of the unnormalized real FFT in bins 2 through 129 inclusive. Let p be this 128-vector. Initialize M to the first p and update M by 0.025(p−M) each frame. Save q=max(0,p−0.8M) and L=ln(1e−15+sum p) in a 24-frame ring. R is the maximum of zero and ln((1e−13+sum p)/(1e−13+sum M)) over index ranges [0,8), [8,24), [24,64), [64,128).
2. Begin at h=15. For a knock candidate let c=h−7. Require R[c]≥0.55, R[c]≥R[c−1], R[c]>R[c+1], L[c]−min(L[c−3],L[c−4])≥0.32 and c−last≥8. Initialize last=−100 and set last=c when these tests pass. For a tone let c=h−2. Require h divisible by four and R[c]≥0.08. Consider the knock first on a tie.
3. Sum q[c], q[c+1] and q[c+2] into Q. Require T=sum Q>1e−15 and, for a tone, max Q≥0.08T. T ranks teaching candidates. The first 128 features are (Q/T)^0.35. The next 128 are (max(0,Q[j]−0.72×mean(Q[j−4…j+4]))/T)^0.45, truncating the averaging window at both edges. L2-normalize each half with a 1e−10 denominator floor. Append six values clipped to [−1,1], (L[c+d]−L[c])/6 for d=−4,−2,0,2,4,7. For tones limit c+d to h. The resulting vector has 262 entries. [Exact extractor](reference/v5_1/signature.py)

### Enrollment and identity matching

Take the first 3–12 ordered teaching clips. Process each in original form and after y[i]=0.2x[i]+0.8y[i−1], starting at zero. Pad each version with 3,200 leading and 1,600 trailing zero samples. Extract candidates of the taught kind. Sort by descending T, earliest first on ties. From each version keep up to six candidates at ≥3% of the strongest, separated by at least eight hops. Store their 262-vectors and waveform references. Reject an enrollment with no retained reference. This trainer is deterministic and has no random seed. Changing the teaching clips invalidates any bound development cut and room history.

For the waveform path, reduce four successive PCM samples to a=.125x₀+.375x₁+.375x₂+.125x₃. Keep A[i]=a[i]−a[i−1]+.12a[i], with the initial predecessor zero. For a knock, find the earliest largest absolute A between 40(h−7) and 40(h−7)+159 inclusive. Start 24 samples before that peak and read 216 samples. For a tone start at 40h+128−408 and read 408 samples. Pad missing pre-capture samples with zeros. The teaching vector discards the first and last 12 samples, subtracts its mean and divides by max(1e−12,L2 norm). At scoring time normalize each of the 25 possible same-width subwindows. W is the largest absolute dot product across lags and enrolled waveforms, capped at one.

For each reference vector compute .32 times the first-half dot product plus .68 times the second-half dot product. Multiply by exp(−.38×mean absolute difference of the six envelope features). S is the maximum across references, clipped to [0,1]. Personal event evidence P=W^0.60 × S^0.40. The strongest waveform and strongest spectral match may come from different exemplars. [Matcher](reference/v5_1/matcher.py)

### Routes, defaults and alerts

| Stream | Score | Transferable cut |
|---|---|---:|
| Generic knock | One event probability G | 0.9974476099014282 |
| Taught knock | Maximum eligible pair score | 0.5995708107948303 |
| Taught single | P at a non-vetoed impact | 0.7988572120666504 |
| Taught tone | Temporal agreement of the two tonal scores | 0.7240808606147766 |

The generic head applies the exported row-major dense kernels and biases in order, with widths 262→48→16→1. Use ReLU after each hidden layer and sigmoid of the final logit clipped to [−30,30]. Share G across knock profiles. For a taught burst set E=P(.5+.5G). Pair the current impact with every non-vetoed preceding impact 8–150 hops earlier. Each pair scores min(Eᵢ,Eⱼ) × (.78+.22×dot of their second 128-vectors). Use the maximum, or zero without a pair. There is no enrolled timing offset.

For a tone, train the v4 tonal template on each original, unfiltered teaching clip. Use its one- or two-section matcher and take the maximum across clips. Its decision clock is 15,712+2,560k. The generic v2 neural graph is unnecessary for tonal landmarks. Round both the landmark score and P to IEEE binary32. On the union of their strictly positive output times, take the maximum of each input in [end−3840,end] and return their geometric mean. Missing support contributes zero. The Python v4 tonal rule gives a link when consecutive anchors each have an eligible matching band. The Kotlin reference implements that rule directly. [V4 feature, template and alignment equations](reference/listener_v4.py) · [Kotlin tonal sections](reference/v5_1/kotlin/Landmarks.kt)

For all routes round the final score once to binary32 and compare inclusively. Emit on the exclusive sample end if at least 32,000 samples elapsed since that profile's previous alert. At startup the first positive crossing is eligible. For each impact end e, veto if any completed 10 ms motion cell in [max(0,floor((e−1)/160)−18),floor((e−1)/160)) has acceleration magnitude ≥1.5 m/s² or a touch. A veto clears the impact pair history. Missing sensors mean stationary. Tonal scoring continues.

A serialized profile contains version 5.1, kind, mode, threshold, waveform and spectral references, and the original v4 tonal sections if required. Bind any calibrated cut to that exact enrollment. On a phone-only enrollment use the table defaults. The research analyzer can replay an enrollment against 3.126 licensed development hours and bind an individual global cut. With this exposure the 0.2/h budget allows zero alerts. Choose the smallest binary32 cut above the largest development negative, then maximize eligible development hits over higher attainable cuts if separately labelled positives are available. Resolve ties toward the lower cut. Hold the cut fixed across rooms. The labelled Room check calibrator additionally reports a proposed owner-specific cut and replays all prompts for cooldown conflicts. [Development calibration](reference/v5_1/calibration.py) · [Labelled calibration](reference/v5/calibration.py)

### Optional room threshold

Maintain one state per profile fingerprint, room and mic route. Start with that profile's global cut. Feed unflagged Room check silence and eligible normal listening intervals. Skip known positive prompts, feedback events and discontinuities. During unlabelled background listening include threshold crossings when updating the background distribution. Retain only one maximum per 480,000 eligible samples, the partial count and partial maximum. Short silence windows can jointly complete a block. Keep the most recent 2,880 completed blocks. A transport gap resets detector history. A different room, route or enrollment gets a separate background state. Persistence needs no microphone audio.

Below 120 complete blocks use the global cut. Otherwise sort the N maxima, take u=x[ceil(.9N)−1] with zero-based indexing, and collect strictly positive excesses x−u. Require ≥12 excesses, positive mean m and population variance v≥1e−14. Fit a generalized Pareto tail by moments with shape ξ=clip((1−m²/v)/2,−.45,.25) and scale σ=m(1−ξ). For target r=.2/h set p=−expm1(−r/120) and A=(number of excesses/N)/p. Fall back if A≤1 or the fit is degenerate. The cut is u+σ×expm1(ξ ln A)/ξ, using u+σ ln A for |ξ|<1e−8. Clamp to [1e−7,1.000001]. An above-one cut can suppress all crossings. Score each block with the preceding cut before learning its maximum. Switch only for following samples. The opt-in Python and Kotlin paths apply this update even when a caller's push crosses a block boundary. The analyzer writes score-only state and can read a preceding session's state for prospective replay. [Python room estimator](reference/v5_1/cfar.py) · [Kotlin room estimator](reference/v5_1/kotlin/RoomThreshold.kt)

### Conformance

The Room check analyzer keys score-only state by the bundle spot label, device and input-route metadata, policy and exact profile. Supply `--room-id` when different rooms share a spot label. Passing the same recording again leaves eligible background exposure unchanged.

The synthetic fixture includes PCM, teaching examples, motion, trained templates, both clocks, full per-hop outputs and exact alert ends. Exercise default, stationary and warmed adaptive replay with irregular push sizes. Compare templates to 1e−7 absolute, final scores to 1e−7 and alert sample ends exactly. In the default-motion fixture the taught burst alerts end at 46,592 and 173,792. Disabling motion admits the handled-phone burst at 114,752. [Fixture](fixtures/v5_1/) · [Python verifier](reference/v5_1/conformance.py) · [JVM command](reference/v5_1/check-kotlin.ps1)

# V5 experimental detector and on-device trainer

The v5 output streams are generic knock and each armed taught knock or tonal profile. A built-in untrained doorbell can use the existing v2 stream. Running that graph adds its own cost. M5 did not meet the knock operating targets. [Results](RESULTS.md) · [Research and design choices](research/M5.md)

### Clock, energy and onset features

Use binary64 internally and normalized mono PCM16 at 16,000 Hz. Frame h starts at 160h and ends at exclusive sample 512+160h, h starting at zero. Left-align complete frames and retain overlap across reads. Emit one score per completed frame, including zeroes before the first candidate. Reset extractor, sensor history, burst memory and cooldown at a new capture, gap or input route. The reference accepts arbitrarily many complete 160-sample sensor cells in a push and an optional final partial cell. Buffer shorter recorder reads upstream. [Extractor](reference/v5/frontend.py) · [Streaming API](reference/v5/detector.py)

For each frame use symmetric Hann w[j] = 0.5−0.5 cos(2πj/511), unnormalized real FFT, squared magnitude P[k], k=0…256. Use 66 edges equally spaced between ln(1+50/700) and ln(1+7600/700), inclusive. Map back by 700 expm1(edge). Mel channel j is the sum of P[k] times the triangular amplitude at k × 16000/512 between edges j, j+1, j+2, zero outside, unit peak, no area normalization. Denote these linear energies E. Apply PCEN directly to linear mel. The only logarithm of energy is in the rise and decay features.

Initialize the per-band background M to the first E. At every frame update M ← M+0.025(E−M), then C = sqrt(2+E/(1e−9+M)^0.85)−sqrt(2). Flux F is the mean over 64 bands of max(0,C−previous C), with previous C initially zero. L = ln(max(1e−14,sum E)). Form 16 bands B by summing max(0,E−0.6M) in contiguous groups of four. Define R = sum E / max(1e−14,sum M). Fine-spectrum concentration Q is the largest power in bins [4,224) divided by max(1e−14,their sum).

Begin candidate decisions at h=10. For an impact, c=h−6 must have F[c]>0.045, F[c]>F[c−1], F[c]≥F[c+1], and L[c+1]−L[c−3]>0.45. Keep it if at least eight frames have elapsed since the previous retained impact, initially −100. For a tone, use c=h−2 on frames h divisible by four with Q≥0.12 and R>0.90. Emit both candidates when both conditions pass, impact first.

For either event, sum B over c,c+1,c+2. The first 16 features S are the square roots of each summed band divided by max(1e−14,the pooled band sum), with the square root taken after division. Append clip((L[c+1]−L[c−3])/6,−1,1), clip((L[c+1]−L[h])/6,−1,1), Q[h], and min(1,3F[c]). The resulting vector V has 20 entries. Enrollment ranks candidates by exp(L[c+1]).

At h keep the top two local FFT maxima in [4,224). Require strict rise on the left, non-strict fall on the right. Sort by descending power and then ascending k. Omit a peak unless its power exceeds 3% of the sum in [4,224). A missing code is zero. For a retained peak, let l,m,r be the logs of the three powers floored at 1e−24. The fractional code is k+clip(0.5(l−r)/min(−1e−12,l−2m+r),−0.5,0.5). Store both codes in strongest-first order.

### Event heads, alert and motion state

Load the row-major 20×24 matrix K, 24 biases, 25 generic coefficients and 192×20 negative bank from the JSON asset. At an impact compute the small learned embedding H=max(0,VK+b). Its generic probability G is sigmoid(H·w[0:24]+w[24]). For any sigmoid clamp the input to [−30,30]. Share G across all armed knock profiles. Tonal candidates use the fine spectral landmarks. The earlier window-level student would require almost a second of context, longer than the default time needed to confirm a double knock. [Weights and bank](artifacts/v5.json) · [Generic training](m5_fit.py)

For a taught profile, J=sigmoid(V·local_weights[0:20]+local_weights[20]). For each exemplar define shape=min(1,Squery·Sexemplar). A taught knock has per-impact evidence Ehit=0.68 max(shape)+0.23 J+0.09 G. A generic knock uses Ehit=G. The most recent 20 non-vetoed impacts store frame, evidence and S. Pair with every previous impact 8–150 frames earlier, inclusive. For each pair score 0.77 min(Ehit_current,Ehit_previous)+0.23 min(1,S·Sprevious). Emit the largest pair score, or zero when no pair qualifies. Optional single-knock mode, for a taught knock only, also offers Ehit itself when Ehit≥0.94. Both paths must cross the profile alert threshold. Burst scoring uses no reference rhythm. The score at the second matching impact is immediately eligible.

For tones compare the strongest query and exemplar codes at their respective ranks. If either primary is absent, skip that exemplar. For primary frequency f in the exemplar and q in the query, pitch=max(0,1−|f−q|/max(0.85,0.013f)). Use the same formula for the second code with constants 1.0 and 0.015. Secondary evidence is 1 if both secondaries are absent and 0 if exactly one is absent. The template evidence is the maximum of 0.64 pitch+0.24 shape+0.12 secondary over exemplars, initially zero. Compute T=0.94 evidence+0.06 J. If the previous tonal candidate is at most eight frames old, score min(T,Tprevious), otherwise zero. Two locally matching frames suffice for a partial press. They can choose different exemplars.

On 10 ms sensor row i mark movement when gravity-removed acceleration magnitude ≥1.5 m/s² or the screen was touched. For an event with exclusive end sample e, j=floor((e−1)/160). Veto an impact if any row in [max(0,j−18),j) is marked. Clear that scorer’s impact history at this veto. Missing sensor values default to stationary. Motion does not suppress a tonal candidate. Veto logic has no look-ahead.

Default thresholds are **0.9536358497697849 taught knock, 0.90 taught tonal, 0.9784074214298004 generic knock**. Use the maximum candidate score at the hop. An inclusive threshold crossing can alert whenever at least 200 frames have passed since that stream’s last alert, initially −1000. Use exclusive end sample e. Persistent sounds can retrigger after two seconds. The reference returns the dense score array and alert samples per ID. [Validated cut file](artifacts/v5-cuts.json) · [Validation-only operating-point selection](m5_operating_point.py)

### Local enrollment, feedback and reconstruction

Use ordered clips from Teach, confirmed response windows or a trimmed “I missed one” event, with at least three takes. Keep the first twelve provided. Keep a stable ordering across rebuilds. The Kotlin implementation returns weights, prototypes and landmarks. Save kind, schema version 5, seed and threshold with these. Retain originals for rebuilding and atomically replace a completed profile. If no eligible events are found, keep the previous profile and request another take. [Python trainer and calibration](reference/v5/trainer.py) · [Kotlin trainer](reference/v5/kotlin/PersonalTrainer.kt) · [Kotlin training features](reference/v5/kotlin/TrainingFeatures.kt)

1. Prefix each take with 3200 zero samples and suffix with 1600. Extract type-appropriate candidates. In descending strength order, earliest first on ties, retain at most eight at ≥2.5% of strongest. Add their original vectors and landmarks to the exemplar list and their vectors to positive training. For augmentation cut units from the unpadded audio at max(0,160(h−7)−3200) for impacts or max(0,160(h−4)−3200) for tones. Take at most 1600 or 4800 samples respectively, ending at the actual clip end.
2. Use supplied nonempty room background clips in order. Otherwise choose the earliest lowest-mean-square nonoverlapping complete 1600-sample block per take, skipping short takes. If none exist, use 1600 zeros. Start negatives with the bundled feature bank. Add candidate vectors from the first eight backgrounds, last five wrong-alert clips and first eight Room check confusers. Use the first 20 seconds of each, same candidate extraction and rank rule, limit 16. Only labelled confusers and wrong events belong in these queues.
3. Use unsigned 32-bit LCG state initialized from seed (default 5). Each draw updates state=(1664525×state+1013904223) modulo 2³², then returns state/2³². Index n by floor(n×draw). For scene j=0…17 choose count=1+j mod 6 for knocks and 1+j mod 2 for tones. Draw delay=0.1+1.1u even for a single event. Start the first unit at sample 3200. For each gap use floor(16000×delay) if j even, or floor(16000×(0.1+1.1u)) on a fresh draw if j odd. Allocate through final start+6400, exclusive.
4. In order draw gain=10^((−30+36u)/20), pole=0.12+0.80u, echo=160+floor(640u). For each start draw a unit index and a force gain 10^((−10+20u)/20). Filter the unit independently with y[n]=(1−pole)x[n]+pole y[n−1], starting at zero, and apply both gains. Add at the start and add a 0.25 copy after the echo delay. This two-tap room response bounds phone work. Benchmark paths use separate measured responses. Draw bed index, then starting sample within that bed, tile circularly from there, add and clip to [−1,1]. Re-extract candidates continuously through each scene. Keep vectors only for the correct type with exclusive end from a labelled start through start+2400 for knocks or +5200 for tones, inclusive. Augmented vectors contribute to fitting alone.
5. Fit a 20-weight logistic head with intercept, initialized to zero. Perform 100 full-batch steps. For each example append a constant 1 to V. Let a=0.5/number of examples of its class and p=sigmoid(w·Vaug). Update w ← w+2(sum a(y−p)Vaug−0.003[w0,…,w19,0]). Use all original and augmented positives and all selected negatives. These deterministic operations require no LiteRT or network service.

### Room check calibration and offline analysis

For each named stream, record the maximum post-veto, pre-threshold score in each half-open response window, using the continuous recording and the same cooldown clock for alert replay. Use unflagged positive windows of that specific sound, and unflagged silence/near/far confusers as negatives. Exclude enrollment windows, walk/return, skipped/wrong prompts and ambiguous positive identities from calibration. If either class is empty keep the default with status `insufficient`. Let N be the highest negative maximum and P the lowest positive maximum. If N<P propose (N+P)/2, otherwise keep the default with status `overlap`. Replay the whole capture at the proposal. If cooldown prevents a positive or any negative alerts, reject the proposal and keep the default. Report this conflict and the candidate value. A session used to choose a threshold measures in-session separation. Validate home performance on another complete session. [Directory/zip analyser](tools/analyze_room_check.py)

### Benchmark definition and parity

EBR in dB is 10 log10(sum of squared **received foreground** / sum of squared **receiving-position background**) on the same sample mask, before common anti-clipping gain and PCM16 conversion. For knocks the mask is the union of the first 800 samples after each scheduled impact. For tones it is the response interval where |received foreground|≥10% of its maximum within that interval. A 0, 18 or 35 dB path loss sets relative foreground norm. The two far paths mix a direct component with a tapered, peak-aligned measured clap response followed by a 1450 Hz two-pole low-pass. Background level is varied independently to hold EBR fixed. The 18 and 35 dB conditions share the same spectral transfer within a series. A loss value describes a simulation, without a metres or SPL conversion. All sweeps, donor selection, force changes and room filters are executable in the [scene generator](m5_scenes.py).

For a Room check, the isolated stems are unavailable. The analyser estimates EBR from peak three-cell mean power over 20 ms cells, subtracts the median cell power of labelled silence, and divides by that silence power. With no quiet window use a within-response 20th-percentile estimate and label it. A zero reference uses one PCM16 LSB squared as a bound. Report unavailable when no positive excess or complete energy cell exists. This peak estimate and the controlled benchmark mask answer different questions.

Parity inputs are wholly synthesized. The zip contains three WAVs per profile, sensor cells and detector PCM. With seed 5 compare every returned score to the JSON within 1e−7, alert samples exactly and all trained weights within 1e−7. The golden sequence also gives audio-only alerts for the motion-veto comparison. The generator checks whole-capture and 130 ms pushes, including a partial final FFT window. [Inputs and expected values](fixtures/v5/) · [Fixture verifier](reference/v5/conformance.py) · [JVM parity harness](reference/v5/kotlin/TrainerParity.kt)

# Android streaming contract v4 · personal profiles

The generic knock and doorbell streams still follow v2. V4 adds one independent, named stream per enrolled household sound. A profile has a type (tonal or knock), three positive WAVs and up to five event-aligned negative WAVs. Enrollment is explicit. The active profile list survives process death. Rebuild fingerprints from the original 16 kHz mono PCM16 WAVs. Divide signed samples by 32768. [Python reference](reference/listener_v4.py) · [Android port](../app/src/main/java/com/littyl/listenfor/PersonalMatcher.kt)

### Analysis and enrollment

Use 512-sample symmetric Hann windows at 320-sample strides and squared unnormalized real FFT magnitudes. RMS uses the unwindowed samples. Define total power as the sum of bins 2 through 223, floored at 1e−18 for division. The dominant peak is the strongest local maximum in bins 4 through 223. Require a strict rise on the left and a non-strict fall on the right. Break ties towards the lower frequency. Concentration is the dominant peak power divided by total power.

Within each half-open band bounded by [4,16,32,64,128,224], retain the strongest local peak above 12% of band power and 0.1% of total power. A query can also offer the second strongest local peak when it exceeds 6% of band power and 0.03% of total power. For a valid peak at bin k, take the natural logs L, M, R of its left, middle and right powers, floored at 1e−24. The fractional shift is 0.5(L−R)/min(L−2M+R,−1e−12), clipped to ±0.5. Encode the peak as floor(8(k+shift)+0.5). Zero means absent. For resonance, sum power in the eight bands bounded by [2,5,9,16,28,48,80,128,224]. The feature in each band is the square root of its fraction of total power.

Right-pad short enrollment clips to 11,712 samples. Compute E(s), the sum of squared RMS over 36 frames from start s. For a single section choose the earliest maximum E. For tonal takes with room for two sections, choose the earliest maximum of min(E(s), E(s+32)). Use the two sections when that minimum is at least 14% of the single-section maximum and both supply at least three tonal anchors. Otherwise keep the single section. A maximum RMS below 0.00018 yields an empty print. Within that run:

* **Tonal.** Choose the earliest maximum of RMS × concentration in each successive six-frame block. Keep anchors with RMS ≥7% of the run peak and concentration ≥0.055. Require three anchors. Between consecutive anchors index every pair of valid frequency codes u and v at their separation d in frames. For Android lookup, quantize frequency codes to cells of width 16. Index all cells within ±12 codes of each enrolled endpoint and frame separations within ±2 of d. The packed key for cells i,j and separation dt is (i << 17) | (j << 6) | (dt+2). The finer frequency and frame checks below disambiguate nearby peaks. An anchor has a harmonic comb when at least three primary octave peaks are within max(3,0.012u) codes of an integer multiple of its lowest primary octave peak.
* **Knock.** Consider frames in descending RMS, earliest first on ties. Require ≥14% of peak RMS, RMS ≥1.4 times the minimum from three frames back through the current frame, and ≥5 frames from all previously selected impacts. Keep up to four and sort by time. Require two impacts. Retain the resonance features and frame offsets of the individual impacts.

### Streaming match

Use the v2 window ends and hop clock. Each 15,712-sample window contains 48 complete analysis frames. Reuse the 40 overlapping frames. Slide the 36-frame print over offsets 0 through 12. At each anchor search ±1 frame for tones or ±2 for knocks, clipped to the aligned start and the end of the available window. Ignore query frames below 0.00018 RMS.

For a tonal query frame require concentration ≥0.035. Let p indicate dominant FFT bins within one bin of each other. A primary enrolled frequency code u matches either query peak in its band within max(2 if p else 4, min(12, 0.007u)) codes. Let m count matching bands, n the number of valid enrolled bands, and F indicate that the query’s dominant bin falls within 0.85 bins of any enrolled primary octave peak. A frame with zero matches votes zero. Define pure-tone evidence as n=1, p true and query concentration ≥max(0.12,0.4 × anchor concentration). The vote is 0.56 min(1,m/min(n,3)) + 0.19 [m≥2 or pure-tone evidence] + 0.25 F. For a harmonic comb, multiply by clip((C−0.55)/0.38,0,1) × (1 if p else 0.82), where C is the dot product of the resonance vectors. This adds a timbre check on combs also found in speech and music.

Keep the largest vote per anchor. Each consecutive pair earns a landmark vote when its observed frequency cells and frame separation hit the enrolled pair index at the common alignment. The Python reference computes the equivalent pair vote from the fine endpoint and offset tests. The section score is 0.35 × fraction of matched adjacent landmarks + 0.65 × mean anchor vote. Keep the maximum across alignments. For a two-section take, score the earlier part four 160 ms hops in the past and the later part now. Use the geometric mean, with zero until both windows exist. This tests the order of the pitch steps and the longer timing pattern.

For a knock query require the current v2 temporal knock score G ≥0.30. At an impact candidate require two preceding frames and RMS ≥1.5 times their minimum. Given the dot product C of the two eight-band resonance vectors, the vote is clip((C−0.72)/0.28,0,1). Keep the best vote at each expected impact offset. The alignment score is 0.8 × mean vote + 0.2 min(1,G/0.65). The expected offsets enforce the enrolled rhythm.

Use the maximum alignment score for each take. Let P and N be the highest positive and negative take scores respectively, with zero for an empty set. The personal score is float32(max(0,P−max(0,N−0.60))). Use the v2 alert state machine with threshold **0.84 for tonal profiles or 0.87 for knock profiles**, independent of generic sensitivity. A new capture creates fresh state. Field test records near misses within 0.10 of the threshold. Feedback uses the 15,712 samples ending at the original custom alert in the marked clip. Deduplicate by event ID and evict the oldest beyond five. Updating, renaming or deleting a profile refreshes the live model list.

The parity fixture enrolls two regions of the existing CC0 conformance WAV, divides the replay PCM16 by four with truncation toward zero and checks every score and alert. It also enrolls each positive as a negative and verifies suppression. [Fixture generator](reference/conformance_v4.py) · [Expected scores](../app/src/androidTest/assets/personal-v4.json) · [Android parity and storage tests](../app/src/androidTest/java/com/littyl/listenfor/PersonalProfileTest.kt)

# Android streaming contract v3

Use v3 explicitly for the experimental generic detector and per-home Teach profiles. The complete v2 contract follows below and is also archived byte-for-byte. [V3 LiteRT graph](artifacts/listener-v3.tflite) · [Frozen operating points](artifacts/settings-v3.json) · [V2 contract](CONTRACT-v2.md)

### Capture and inference

Use 16 kHz mono normalized PCM, dividing signed PCM16 samples by 32768. At startup wait for 15,712 samples. Invoke once per 2,560 subsequent samples. Use the exclusive end sample for alert timestamps. Reset history, cooldown and rearm on a capture gap or route change. Keep the saved per-home profile across restarts.

| Ordinal | Type and shape | Contents |
|---|---|---|
| Input 0 | float32 [15712] | Oldest to newest PCM |
| Output 0 | float32 [1,10] | Single impact, paired impact, tonal support, tonal classifier, generic knock/bell/other, group knock/bell/other |
| Output 1 | float32 [1,128] | Unit embedding for this exact window |

The two semantic networks each produce a three-way softmax. V3 averages their probabilities. The graph computes the impact, tonal and group outputs using the M2 acoustic stages. The embedding combines the student's 64-dimensional pre-activation representation with its 64-band peak spectrum. Center and normalize the spectrum, suppress its half for a spectral range below 0.01 dB, concatenate with 0.65 times the normalized learned representation, then normalize the concatenation. Clients consume the exported embedding directly.

For each label compute the generic decision score G with the mode in the v3 settings and the equations in the v2 score table below. The additional ablation “semantic temporal” applies the same 13-hop history calculation directly to the generic class probability. Read generic threshold T for the requested sensitivity from the v3 settings. Profile matching and generic detection share one cooldown and one quiet counter per label.

Both v3 labels use temporal mode. The v3 Balanced thresholds are 0.7425846457481384 for knock and 0.8282579183578491 for doorbell. The manifest binds the graph and settings by SHA-256 and declares both output shapes. [V3 deployment manifest](artifacts/deployment-v3.json)

### Teach and feedback

A new home stores schema version 3 and independent state for knock and doorbell. Each label has an ordered queue of up to three Teach vectors, one optional confirmed vector, a queue of up to five wrong-alert vectors and an integer offset initially zero. Preserve vector order. Use float32 dot products and Euclidean normalization. Reject nonfinite vectors or norms below 0.000001.

* **Teach** records one unit embedding per take, appending to the Teach queue and evicting the oldest beyond three.
* **Yes** adds confirmed evidence. Initialize the confirmed vector to the event vector Z, or replace it with unit(0.8 × previous + 0.2 × Z). Reduce a positive offset by one.
* **No / That alert was wrong** appends Z to the wrong-alert queue, evicts the oldest beyond five, and increments the offset up to +4.
* **Missed** applies the same confirmed-vector update as Yes and decrements the offset down to −4.

For a Yes or No at a known alert, select the exact 15,712 samples ending at that alert. When only a tagged clip is available, including a Teach or Missed example, divide it into successive 800-sample cells, include the final partial cell, and choose the earliest maximum of summed squared PCM. Center the window at 800 × cell index + 400. Clamp the start to [0, max(0, clip length − 15712)]. Right-pad a short clip with zeroes. Reject empty clips and clips with peak absolute amplitude below 0.00001. Store only the unit embedding. Serialize updates per home and replace the profile atomically. An optional unique feedback ID makes retries idempotent within a FIFO of the last 64 applied IDs, shared across labels.

For each hop let δ = 0.01 × offset. Generic evidence is G / max(0.000001, T + δ). With no Teach or confirmed vector use this value directly. Otherwise form P as the unit sum of all Teach vectors and the optional confirmed vector, each receiving one vote. For the current embedding E compute S = dot(E, P). If wrong-alert vectors exist, subtract max(0, max over wrong vectors W of dot(E, W) − 0.80). The personal evidence is max(0, S − 0.76) / max(0.000001, 0.95 + δ − 0.76). The final score is the larger of personal and generic evidence. It represents a threshold ratio and can exceed one. Apply the v2 alert state machine with inclusive threshold 1.0, strict quiet threshold 0.4 and a two-second per-label cooldown.

### Reference and conformance

~~~powershell
& .venv/Scripts/python -I reference/stream_detect.py teaching.wav --version 3 --profile home.json --feedback teach --label doorbell
& .venv/Scripts/python -I reference/stream_detect.py session.wav --version 3 --profile home.json
& .venv/Scripts/python -I reference/stream_detect.py session.wav --version 3 --profile home.json --feedback no --label doorbell --sample 128352 --feedback-id alert-17
~~~

The existing reference default is v1. A v3 invocation without a profile runs the generic detector. At Balanced the fixture emits a knock at exclusive sample 25,952 and a bell at 125,792. It checks raw outputs, embeddings, event timestamps, a positive prototype match and suppression by a wrong-alert example. The profile trace enrolls the window ending at 125,792, then replays the fixture after Teach and again after No on that vector. Compare CPU values with absolute tolerance 0.005 and compare alert samples exactly on the fixture. The runtime ledger records numerical parity, single-thread timings and the release SHA-256. [Reference](reference/listener_v3.py) · [Fixture WAV](reference/conformance-v2-alerts.wav) · [V3 expectations](reference/conformance-v3.json) · [Runtime](metrics/m3-runtime.json)

# Android streaming contract v2

The M2 detector takes a single window of mono PCM and returns ten scores. The flatbuffer contains the spectral analysis, short-impact classifier, rhythm and tonal features, group verifier and fine-tuned PANNs MobileNetV1. The host owns the rolling window, short score history and per-label notification state. Use the graph and settings from the same release. [M2 waveform model](artifacts/listener-v2.tflite) · [M2 settings](artifacts/settings-v2.json) · [Reference decisions](reference/listener_v2.py)

Existing integrations can continue using the v1 model, settings, fixture and API. The reference CLI defaults to v1 for existing callers. Select M2 explicitly with `python -I reference/stream_detect.py reference/conformance.wav --version 2 --sensitivity Balanced`. [V1 contract](CONTRACT-v1.md) · [V1 model](artifacts/context.tflite)

## Capture and tensors

Use the built-in mic, mono PCM at 16,000 Hz. Convert signed PCM16 by dividing by 32,768. Continuously resample first if capture runs at another rate. Feed unmodified normalized samples into the graph. Reset buffers, score history and alert state on a route change, capture restart or lost audio.

| Ordinal | Shape and type | Contents |
|---|---|---|
| Input 0 | [15712] float32 | Chronological PCM, oldest sample first |
| Output 0 | [1,10] float32 | Copy this vector after each invocation |

The first window ends at exclusive sample 15,712 (0.982 s). Advance exactly 2,560 samples (160 ms) per invocation. Retain overlap across recorder reads of arbitrary size. Discard an incomplete final window. Never pad at startup. Timestamp an emitted event with the exclusive window end divided by 16,000.

| Output index | Value |
|---:|---|
| 0 | Strongest individual impact probability |
| 1 | Verified impact pair with timing and regularity penalty |
| 2 | Maximum fraction of tonal frames in a short sustained group |
| 3 | Short tonal classifier probability |
| 4, 5, 6 | MobileNet probabilities for knock, doorbell, other |
| 7, 8, 9 | Group verifier probabilities for knock, doorbell, other |

## Decision scores

Read the two entries of `modes` in label order, knock then doorbell. Let I, P, T and B denote outputs 0–3. Let K and D denote outputs 4 and 5. Let Gk and Gb denote outputs 7 and 8. Set U = B × min(1, 1.5 × T).

| Mode | Knock | Doorbell |
|---|---|---|
| frame (lab control) | I | B |
| physical | P | U |
| mobile | K | D |
| combined | sqrt(P × K) | sqrt(U × D) |
| group | cbrt(P × K × Gk) | cbrt(U × D × Gb) |
| temporal | History-adjusted group knock score | History-adjusted group bell score |

For a temporal mode, let g[t] be that label's group score at hop t, with zero before startup. Compute sqrt(g[t] × max(g[t−1], g[t−2])) × (1 − 0.85 × max(g[t−12], …, g[t−8])). Keep twelve past group scores per temporal label. Other modes use only this hop. The Python reference uses float32 for these score combinations.

## Alert state

Select the mode-specific pair of sensitivity thresholds from the keys `Low`, `Balanced` (default) or `High`. Each label starts armed with quiet count 10 and last-alert sample −32,000. Apply the following once per complete window in knock-then-doorbell order.

1. If the decision score is strictly below 0.4 × the threshold, increment the quiet count.
2. Otherwise, emit if the score reaches the threshold, at least 32,000 samples have passed since the last alert for this label, and the quiet count is at least three. On emission, set last-alert to the exclusive end sample and quiet count to zero.
3. On any other nonquiet hop, reset a quiet count below three to zero. A count of three or greater stays armed until an emission.

A class can fire again exactly at the cooldown boundary. Sustained confusers can generate a first false alert. Rearming requires three consecutive quiet hops, which limits repeat alerts from continuing activity. Both classes may fire in one hop.

## Validated operating point

Knocks use **temporal** and doorbells use **temporal**. Compare scores inclusively against the stored thresholds.

| Sensitivity | Knock | Doorbell |
| --- | --- | --- |
| Low | 0.86080082654953 | 0.9409708380699158 |
| Balanced | 0.76800137758255 | 0.9016180634498596 |
| High | 0.721921294927597 | 0.847520979642868 |

The graph occupies 9,224,684 bytes. Its SHA-256 is `550da163bd9f894464a48028136bf99c351847f50454ccc515633fe4db9ea78a`. Measured CPU graph time was 14.73 ms median and 16.14 ms p95. [Machine-readable deployment](artifacts/deployment-v2.json)

## Runtime and integration checks

At Balanced, the positive v2 fixture emits a knock at exclusive sample **25,952** and a doorbell at **128,352**. Both timestamps are measured from the beginning of the fixture. The older fixture exercises every raw channel and produces zero v2 alerts. [Positive v2 WAV](reference/conformance-v2-alerts.wav) · [Expected events, scores and credits](reference/conformance-v2.json)

Use the standard LiteRT CPU interpreter with builtin operators. The graph uses RFFT2D, complex magnitude, convolution, reduction and gather operations. Large learned kernels use fp16 storage with explicit dequantization. Spectral floors, timing logic and external tensors use float32. Compare the complete sequence of window end samples, raw output vector, decision scores and alerts on the v1 CC0 WAV against the v2 trace. Tiny numerical differences near empirical thresholds can change a decision on a different delegate. [Fixture](reference/conformance.wav) · [V2 trace](reference/conformance-v2.json) · [Artifact digest and measured CPU](metrics/m2-runtime.json) · [Performance and release decision](RESULTS.md)
