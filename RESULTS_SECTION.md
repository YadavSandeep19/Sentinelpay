# Results section draft (SentinelPay)

Paste into the paper and adjust the section numbers. All numbers come from
`ml/results/`. Figures are in `ml/figures/`. This version replaces the earlier three seed
draft.

---

## VI. EXPERIMENTAL SETUP

All experiments use synthetic event streams produced by the generator described in
Section IV. For the detector comparison and for RQ1 and RQ3, each dataset covers 1,000
customers over 60 days and contains about 30,000 sessions, of which roughly 0.7 percent
are attack sessions. Fifteen datasets were built, one for each combination of three
overlap levels (0.0, 0.5 and 1.0) and five random seeds (42 to 46).

For RQ2 the generator was extended with an adaptive attacker, and larger datasets were
used because spreading an attack over k sessions reduces the number of independent
campaigns. Each RQ2 dataset covers 2,000 customers over 60 days and contains about
60,300 sessions. Four spread levels (k = 1, 2, 3 and 4) were combined with five seeds
(42 to 46), giving 20 datasets. The campaign rate was divided by k so that the number of
attack sessions stays close to 400 in every dataset. The test sets contain 124 campaigns
at k = 1 and 34 campaigns at k = 4.

Two evaluation splits were used. The main one is a customer grouped split: customers are
divided 70 to 30 into a training and a test group, so no customer appears on both sides.
The second is a time ordered split: sessions that start before the 70th percentile of
start time form the training set, and later sessions form the test set. The two splits
answer different questions. The grouped split asks whether a detector transfers to
customers it has never seen. The time ordered split asks whether a detector trained on the
past still works on the future, which is how a deployed system is used.

The unsupervised and statistical detectors are fitted on normal training sessions only.
Their alert threshold is the 99th percentile of the scores on held out normal sessions
from the training period. A supervised Random Forest is included as a reference point, not
as a proposed method, because it sees the synthetic labels during training.

Unless stated otherwise, recall is reported at an alert budget of one percent of the test
sessions, which is the third false positive definition in Section V. This keeps the
comparison fair, since detectors that simply raise more alerts would otherwise look
better. Each test set contains between 54 and 88 attack sessions under the grouped split
and between 74 and 111 under the time ordered split.

---

## VII. RESULTS

### A. Detector comparison

Table I reports PR-AUC, recall at the alert budget, the standard false positive rate and
the false alert share for the five detectors and the supervised reference under the
grouped split, as a mean and standard deviation over five seeds. Figure 2 shows how PR-AUC
changes with the overlap level.

**Table I. Detector comparison, grouped split (mean and standard deviation over five seeds).**

| Overlap | Detector | PR-AUC | Recall at budget | Standard FPR | False alert share |
|---|---|---|---|---|---|
| 0.0 | Rules | 0.625 ± 0.022 | 0.793 ± 0.021 | 0.003 ± 0.000 | 0.305 ± 0.032 |
| 0.0 | Z-score | 0.682 ± 0.050 | 0.745 ± 0.051 | 0.021 ± 0.002 | 0.732 ± 0.030 |
| 0.0 | LOF | 0.598 ± 0.074 | 0.610 ± 0.055 | 0.008 ± 0.001 | 0.570 ± 0.031 |
| 0.0 | Isolation Forest | 0.557 ± 0.033 | 0.528 ± 0.049 | 0.008 ± 0.001 | 0.595 ± 0.030 |
| 0.0 | One-Class SVM | 0.986 ± 0.011 | 0.979 ± 0.018 | 0.009 ± 0.002 | 0.517 ± 0.039 |
| 0.0 | Random Forest (ref.) | 0.993 ± 0.008 | 0.991 ± 0.013 | 0.001 ± 0.001 | 0.076 ± 0.078 |
| 0.5 | Rules | 0.277 ± 0.038 | 0.310 ± 0.049 | 0.024 ± 0.002 | 0.796 ± 0.027 |
| 0.5 | Z-score | 0.578 ± 0.042 | 0.537 ± 0.047 | 0.016 ± 0.001 | 0.766 ± 0.027 |
| 0.5 | LOF | 0.279 ± 0.065 | 0.380 ± 0.053 | 0.010 ± 0.001 | 0.727 ± 0.058 |
| 0.5 | Isolation Forest | 0.721 ± 0.029 | 0.702 ± 0.032 | 0.011 ± 0.002 | 0.650 ± 0.070 |
| 0.5 | One-Class SVM | 0.837 ± 0.025 | 0.842 ± 0.045 | 0.018 ± 0.005 | 0.704 ± 0.068 |
| 0.5 | Random Forest (ref.) | 0.886 ± 0.030 | 0.863 ± 0.033 | 0.004 ± 0.000 | 0.366 ± 0.027 |
| 1.0 | Rules | 0.136 ± 0.026 | 0.174 ± 0.052 | 0.049 ± 0.002 | 0.896 ± 0.007 |
| 1.0 | Z-score | 0.324 ± 0.052 | 0.310 ± 0.078 | 0.023 ± 0.003 | 0.868 ± 0.024 |
| 1.0 | LOF | 0.375 ± 0.107 | 0.373 ± 0.090 | 0.010 ± 0.002 | 0.699 ± 0.043 |
| 1.0 | Isolation Forest | 0.518 ± 0.038 | 0.516 ± 0.053 | 0.009 ± 0.002 | 0.660 ± 0.075 |
| 1.0 | One-Class SVM | 0.732 ± 0.021 | 0.739 ± 0.032 | 0.010 ± 0.001 | 0.587 ± 0.041 |
| 1.0 | Random Forest (ref.) | 0.860 ± 0.011 | 0.839 ± 0.015 | 0.006 ± 0.003 | 0.410 ± 0.130 |

The fixed rule baseline is the clearest case. On clean data it reaches a recall of 0.79 at
a standard false positive rate of 0.003, which is what a rule set is designed for. Once
benign irregularities become common, the same rules keep firing on ordinary customer
behaviour. At the highest overlap level their false positive rate rises to 0.049, nine out
of ten alerts are false, and recall falls to 0.17. The rules themselves did not change, only
the population around them did, which is the point of varying the overlap level.

Among the unsupervised detectors, One-Class SVM is the strongest at every overlap level,
with PR-AUC falling from 0.99 to 0.73. Isolation Forest is second at the two higher
overlap levels. Its behaviour on clean data is harder to explain, since PR-AUC is lower at
overlap 0.0 (0.557) than at overlap 0.5 (0.721). ROC-AUC stays high in both cases (0.944
and 0.955), so the model ranks most attacks above most normal sessions, but the very top of
the ranking is polluted. A likely cause is that clean normal sessions form a small number
of nearly identical feature vectors, which compresses the isolation depths and makes a few
harmless outliers score as high as the attacks. This has not been confirmed and is left
for further work.

Local Outlier Factor is unstable, with a standard deviation of 0.107 at overlap 1.0 and
the lowest PR-AUC among the unsupervised detectors at overlap 0.5. During development it
also required a small amount of jitter on the standardised features, because many sessions
share an identical feature vector and the local density estimate becomes unusable when
duplicates are present. That sensitivity is itself a practical finding for session level
features, which are discrete and repeat often.

The supervised reference stays above every unsupervised detector, as expected. The gap to
One-Class SVM is small on clean data and grows to 0.13 PR-AUC at overlap 1.0, so the
reference and the best unsupervised detector are close only when the two classes are well
separated.

### B. Time ordered split

Table II repeats the comparison with the time ordered split.

**Table II. Detector comparison, time ordered split (mean and standard deviation over five seeds).**

| Overlap | Detector | PR-AUC | Recall at budget |
|---|---|---|---|
| 0.0 | Rules | 0.624 ± 0.034 | 0.712 ± 0.044 |
| 0.0 | Z-score | 0.651 ± 0.047 | 0.660 ± 0.047 |
| 0.0 | LOF | 0.577 ± 0.037 | 0.491 ± 0.068 |
| 0.0 | Isolation Forest | 0.553 ± 0.056 | 0.499 ± 0.035 |
| 0.0 | One-Class SVM | 0.983 ± 0.006 | 0.919 ± 0.053 |
| 0.0 | Random Forest (ref.) | 0.992 ± 0.005 | 0.928 ± 0.061 |
| 0.5 | Rules | 0.281 ± 0.023 | 0.307 ± 0.038 |
| 0.5 | Z-score | 0.558 ± 0.060 | 0.509 ± 0.042 |
| 0.5 | LOF | 0.321 ± 0.096 | 0.355 ± 0.076 |
| 0.5 | Isolation Forest | 0.711 ± 0.019 | 0.651 ± 0.038 |
| 0.5 | One-Class SVM | 0.847 ± 0.023 | 0.803 ± 0.023 |
| 0.5 | Random Forest (ref.) | 0.905 ± 0.034 | 0.847 ± 0.046 |
| 1.0 | Rules | 0.135 ± 0.052 | 0.150 ± 0.056 |
| 1.0 | Z-score | 0.326 ± 0.065 | 0.283 ± 0.058 |
| 1.0 | LOF | 0.348 ± 0.023 | 0.385 ± 0.044 |
| 1.0 | Isolation Forest | 0.518 ± 0.027 | 0.466 ± 0.047 |
| 1.0 | One-Class SVM | 0.741 ± 0.018 | 0.712 ± 0.024 |
| 1.0 | Random Forest (ref.) | 0.831 ± 0.032 | 0.781 ± 0.035 |

The picture is the same as under the grouped split. The ordering of the detectors by
PR-AUC is identical at every overlap level, and the individual values differ by amounts
comparable to the seed variation. Training on the past and testing on the future therefore does not
reveal a drift problem in this data, which is expected, because the generator draws each
customer's behaviour from a fixed profile and has no concept drift. This result should be
read as a check that the grouped split did not flatter the detectors through some leak
between customers, and not as evidence that the detectors are robust to real behavioural
drift.

One difference is visible on clean data. Recall at the alert budget for One-Class SVM is
0.919 under the time ordered split against 0.979 under the grouped split, and the Random
Forest drops from 0.991 to 0.928. The time ordered test sets contain more attack sessions
(up to 111 against 88), and the one percent budget is about 90 alerts, so the budget alone
caps the achievable recall below 1.0. Part of the drop is therefore a budget effect and not
a loss of ranking quality. PR-AUC, which
does not depend on the budget, is nearly identical (0.983 against 0.986 for One-Class SVM).

### C. RQ1: contribution of evidence categories

Figure 3 shows the change in PR-AUC when one evidence category is removed from the
Isolation Forest feature set, under the grouped split. A negative bar means the category
was carrying information.

At overlap 0.5 the temporal category is the most important, with a drop of 0.215, followed
by device with 0.117 and transactional with 0.083. Authentication contributes 0.047.
Removing the behavioural category changes almost nothing (a drop of 0.010 with a standard
deviation of 0.036 across seeds), and at overlap 1.0 it slightly improves PR-AUC, which
means action count and the beneficiary flag add little once the other categories are
present. At overlap 1.0 device becomes almost as important as temporal, with drops of 0.194
and 0.216. Given a seed to seed standard deviation of about 0.05 for each of these, the
two are not clearly different, and the safe statement is that temporal, device and
transactional features together carry most of the signal.

The time ordered split gives the same ranking. At overlap 0.5 the drops are 0.165 for
temporal, 0.115 for device and 0.087 for transactional, and at overlap 1.0 they are 0.247,
0.186 and 0.116. The two splits agree on which categories matter, and the individual
values differ by amounts comparable to the seed variation.

On clean data the ablation gives a different answer under the grouped split. Removing
device or transactional features slightly improves PR-AUC, by 0.046 and 0.019, while
removing temporal, behavioural or authentication features hurts by between 0.049 and 0.092.
The device effect has a standard deviation of 0.041 across seeds, and under the time ordered
split it shrinks to 0.009 with a standard deviation of 0.027. The improvement on clean data
is therefore not reliable and is not interpreted further. It is consistent with the weak
Isolation Forest result at overlap 0.0 discussed above, but it does not explain it.

The cumulative variants tell the same story from the other side. Starting from
transactional features alone and adding categories one at a time, PR-AUC at overlap 0.5
only reaches the full value when the temporal category is added last, moving from 0.511 to
0.716. At overlap 1.0 the same step moves it from 0.288 to 0.509. The time ordered split
gives 0.551 to 0.712 and 0.263 to 0.497.

Two cautions apply to these numbers. First, the temporal advantage is partly an artefact of
the generator, because attacks that are not stealthy begin at a random hour while normal
customers log in close to their usual hour. The stealthy variants were time matched to the
victim's usual hour for exactly this reason, but they are only a fraction of attacks at
moderate overlap. Second, each test set contains between 54 and 88 attack sessions, so
differences smaller than about 0.05 PR-AUC should not be read as meaningful.

Per scenario recall explains one systematic gap. Impossible travel is detected in about
half of its sessions by Isolation Forest at every overlap level (0.50, 0.50 and 0.49 for
the full feature set), which is the maximum that single session correlation can reach for
this scenario, because the first of the two sessions is by construction indistinguishable
from a normal login. This is the simplest example of the problem studied in RQ2.

### D. RQ2: robustness to an attacker who spreads activity

In this experiment a single takeover is divided over k sessions on consecutive days. The
attacker uses a device that is already known for the victim, stays inside the victim's home
region and logs in close to the usual hour, so the device and location features give no
signal. The total evidence is held constant, which means three failed logins, one new
beneficiary and four transfers of roughly twice the usual amount, distributed across the
k sessions.

Figure 4 shows session recall at the alert budget. Table III gives the same numbers for a
single session and for a 96 hour correlation window.

**Table III. Session recall at the one percent alert budget, mean over five seeds.**

| Detector | Window | k = 1 | k = 2 | k = 3 | k = 4 |
|---|---|---|---|---|---|
| Rules | single session | 0.321 | 0.000 | 0.000 | 0.000 |
| Rules | 96 h | 0.533 | 0.199 | 0.130 | 0.129 |
| Isolation Forest | single session | 1.000 | 0.500 | 0.333 | 0.250 |
| Isolation Forest | 96 h | 1.000 | 0.864 | 0.615 | 0.535 |
| One-Class SVM | single session | 1.000 | 1.000 | 0.956 | 0.848 |
| One-Class SVM | 96 h | 1.000 | 0.973 | 0.671 | 0.516 |

Three observations follow from the table.

The fixed rules collapse first. As soon as the attack is divided over two sessions, no
single session contains three failed logins or a new beneficiary followed by a large
transfer, and session level recall reaches zero. Thresholds that were tuned on complete
attacks have nothing left to fire on.

Isolation Forest degrades in proportion to the spread. Recall follows 1.00, 0.50, 0.33 and
0.25, which is close to 1/k. In this design only the session that adds the beneficiary
carries enough evidence to stand out, so the detector finds one session per campaign
regardless of k. This is an honest consequence of how the campaign was built and should
not be read as a general law.

Correlation windows recover a substantial part of the loss for the two detectors that lose
recall. Define the recovery share as the part of the lost recall that a window wins back.
For Isolation Forest the 96 hour window recovers 73 percent at k = 2, 42 percent at k = 3
and 38 percent at k = 4. The 168 hour window performs worse than the 96 hour window for
Isolation Forest in every case, because a longer window also pulls in unrelated sessions
and blurs the totals. The best window length is therefore a tuning decision, not a case of
longer being better, and for the rules the longest window happens to help most at k = 4,
so the best length also depends on the detector.

One-Class SVM behaves in the opposite way. It is the most robust detector without any
window, holding a recall of 0.85 even at k = 4, and adding window features makes it worse,
down to 0.52 at k = 4, with 39 additional false positives at k = 3 and 46 at k = 4 inside
the same alert budget. The seven window features are added to the nine session features
before standardisation, so the radial basis kernel has to spread its attention over a
larger space in which most dimensions are constant for normal customers. This explanation
was not tested separately and is stated as a hypothesis. The practical conclusion is that a
correlation window is not a free improvement, and it has to be evaluated per detector.

Campaign level recall, meaning the share of campaigns with at least one session inside the
alert budget, stays at or above 0.95 for both unsupervised detectors at every value of k.
Reporting only this metric would hide the entire effect, since session level recall falls
to 0.25 in the same runs. The difference between the two views matters operationally,
because an analyst who receives one alert out of a four session campaign still has to
reconstruct the rest of it.

### E. RQ3: sensitivity to the choice of false positive measure

Figure 5 shows the rank of each detector under the five false positive definitions at
overlap 0.5, grouped split, where rank 1 is best. The ranking is not stable.

Local Outlier Factor is ranked first under the standard false positive rate and fourth
under recall at a fixed alert budget. One-Class SVM is first under three definitions and
fourth under the standard false positive rate. Isolation Forest is second under four
definitions and first under the false alert share. The same five detectors and the same
five datasets therefore produce different winners depending only on which number is
reported.

The winner under the standard false positive rate also changes with the overlap level. In
the grouped split it is the rule baseline at overlap 0.0, Local Outlier Factor at 0.5 and
Isolation Forest at 1.0, while One-Class SVM leads recall at budget and alert reduction at
all three levels. Under the time ordered split the rankings are almost identical, with two
differences. One-Class SVM is third and not fourth under the standard false positive rate
at overlap 0.5, and at overlap 1.0 it ranks first under all five definitions.

The reason is visible in the alert counts. The standard false positive rate divides by the
number of normal sessions, which is about 9,000 in each test set, so a detector that raises
few alerts scores well even when it finds few attacks. Recall at a fixed alert budget holds
the alert volume constant and rewards what an analyst would actually see. At overlap 0.5 the
rule baseline raises 277 alerts on average while Isolation Forest raises 153, and comparing
their false positive rates without noting that difference is misleading.

This is the practical answer to RQ3. Results from different papers cannot be compared unless
the false positive definition and the alert volume are stated together. The five definitions
used here are not exhaustive, but they are enough to show that the choice changes the
conclusion.

---

## VIII. LIMITATIONS

The data is synthetic and the labels come from the generator, so every result measures how
well a detector recovers patterns that were deliberately placed in the data. No claim is
made about real banking traffic.

The attack rate is far above reality. Attack sessions make up roughly 0.7 percent of all
sessions, while published studies of online banking fraud report rates well below 0.1
percent. The higher rate was chosen so that each test set contains enough attacks for the
metrics to be stable. Precision figures in particular would be much lower at a realistic
base rate.

The time ordered split trains on earlier sessions and tests on later ones, but the
generator has no behavioural drift, so the split cannot show how the detectors cope when
customers change their habits over time. A drifting generator would be a stricter test.

The detector comparison, RQ1 and RQ3 use five seeds, as does RQ2. Five seeds are enough to
show large effects and not enough to separate differences smaller than the seed to seed
standard deviation, which is between 0.02 and 0.10 PR-AUC depending on the detector.

Two results are reported without a confirmed explanation, the weak Isolation Forest
performance on clean data and the loss of accuracy when window features are given to
One-Class SVM. Both are stated as observations with a hypothesis attached.

The RQ2 adaptive attacker follows one fixed strategy, with the evidence split evenly across
sessions. A real attacker could choose an uneven split, longer gaps or a partial withdrawal
of activity after a failed attempt.

---

## Figure captions

- **Fig. 2.** PR-AUC of each detector against the overlap level. Error bars show the
  standard deviation over five seeds. The Random Forest is a supervised reference.
- **Fig. 3.** Change in PR-AUC when one evidence category is removed from the Isolation
  Forest feature set, at three overlap levels. Negative values mean the category was
  contributing.
- **Fig. 4.** Session recall at a one percent alert budget as a single attack is spread over
  k sessions, with single session correlation and with a 96 hour correlation window.
- **Fig. 5.** Rank of each detector under the five false positive definitions at overlap 0.5.
  Rank 1 is best. Darker cells are better ranks.

---

## Notes for Sandeep (not for the paper)

1. The split statement in Section V of the paper ("earlier sessions for training and later
   sessions for testing") is now true, because of the time ordered split. Keep it and
   point to Section VI.
2. Replace Figure 1 with docs/Fig_1_final_v2.svg. Redis is not in the system any more, so
   remove it from the stack description too.
3. The paper is written in future tense in places ("the next phase of the work covers
   implementing the generator and the pipeline"). Move all of it to past tense.
4. The expected outcomes section should be replaced by the results above, not kept alongside.
5. The detection layer description should say that the live service runs all five
   detectors and shows which of them alerted.
