# ERENO core and API

The Java module of ERENO 2.0. It generates synthetic IEC 61850 traffic (GOOSE on the station bus, Sampled Values on the process bus), injects labelled attacks, writes ARFF/CSV datasets and trains and evaluates Weka classifiers. It also serves the HTTP API the [UI](../app/) uses.

This module is forked from [sequincozes/ereno](https://github.com/sequincozes/ereno). All credit for the original core goes to @sequincozes and his team. This repository is a stepping stone before the work is integrated into [sequincozes/ereno-2.0](https://github.com/sequincozes/ereno-2.0).

Run every command from this folder (`api/`): config files, `electrical-sources/`, `target/` and `runs/` are resolved against the working directory.

## Build and run

Requirements: JDK 11+ and Maven (or `./mvnw`).

```bash
mvn clean package                                    # target/ERENO-1.0-SNAPSHOT-uber.jar
java -jar target/ERENO-1.0-SNAPSHOT-uber.jar config/actions/action_create_benign.json
java -jar target/ERENO-1.0-SNAPSHOT-uber.jar config/pipelines/pipeline_quickstart.json
java -jar target/ERENO-1.0-SNAPSHOT-uber.jar serve   # HTTP API for the UI (127.0.0.1:8080)
```

The jar's main class is `br.ufu.facom.ereno.ActionRunner`. It takes one JSON file whose `action` field says what to do. The quickstart pipeline reads the benign file that `action_create_benign.json` writes with seed 42, so run that one first.

## Actions

| `action` | Class (`actions/`) | What it does |
|---|---|---|
| `create_benign` | `CreateBenignAction` | Simulates a merging unit (SV from `electrical-sources/`) and a protection IED (GOOSE). Writes `{seed}_{fault}%fault_benign_data.arff` plus an `.sv.csv` sidecar with the raw SV stream |
| `create_attack_dataset` (alias `create_training`) | `CreateAttackDatasetAction` | Loads a benign file, builds one segment per entry of `attackSegments[]`, labels and merges them by timestamp |
| `train_model` | `TrainModelAction` | Trains Weka classifiers (J48, RandomForest, NaiveBayes, REPTree, IBk) |
| `evaluate`, `comprehensive_evaluate`, `compare` | `EvaluateAction`, ... | Evaluates and compares trained models |
| `merge_ied_datasets` | `MergeIedDatasetsAction` | Merges per-IED datasets by GOOSE timestamp and adds an `iedId` column (used by multi-IED runs) |
| `pipeline` | `ActionRunner` + `parallel/` | Chains actions, with loops over seeds, segments or parameters, parallel jobs and phases that expand a template over a grid of values |

Outputs go under `target/` (`benign_data/`, `training/`, `models/`, `evaluation/`, `tracking/`, `temp_configs/`). Runs started from the API go to `runs/{id}/` instead.

## Configuration (`config/`)

- `config/actions/`: one example per action. A benign config has `generation` (message count, fault probability, SV strategy), `gooseFlow` and `setupIED` (the IED's GOOSE identity and timing), `electricalSources` and `randomSeed`.
- `config/attacks/`: one template per attack. The API reads these templates to build the UI forms, so a new template shows up in the UI without frontend changes.
- `config/pipelines/`: pipelines, from `pipeline_quickstart.json` to the uc10 variant evaluation grids.

Ranges are written as `{min, max}`. Two conventions to know: a `delayMs` range whose max is below 10 is read as seconds, and probabilities above 1 are read as percentages.

## Attacks

| uc | `attackType` | Label |
|---|---|---|
| uc01 | `random_replay` | `random_replay` |
| uc02 | `inverse_replay` | `inverse_replay` |
| uc03 | `masquerade_fault` | `masquerade_fake_fault` |
| uc04 | `masquerade_normal` | `masquerade_fake_normal` |
| uc05 | `injection` | `injection` |
| uc06 | `high_stnum_injection` | `high_StNum` |
| uc07 | `flooding` | `poisoned_high_rate` |
| uc08 | `grayhole` | `grayhole` |
| uc09 | `oriented_grayhole` | `oriented_grayhole` |
| uc10 | `delayed_replay` (+ `_batch_dump`, `_backoff`, `_double_drop`) | `delayed_replay` |
| uc11 | `programmable` (rule list of set/add/scale/drop/duplicate on GOOSE fields) | `programmable` |

Each attack is a creator plus an IED in `attacks/ucXX/`. Classes ending in `C` read their parameters from the JSON template. Classes without the suffix are the original hardcoded versions, used only when the action sets `input.useLegacy=true`.

To add an attack:
1. Write the creator and IED (`C` variant, randomness only through `ConfigLoader.RNG`).
2. Append its label to the **end** of `util/Labels.LABELS`. The order defines the ARFF class domain, so inserting in the middle changes existing indexes.
3. Add its `attackType` to `CreateAttackDatasetAction.createAttackDevice` and to `api/AttackCatalog`.
4. Add the segment prefix to `getLabelForSegmentName`.
5. Add a template to `config/attacks/`.

## Dataset columns

Every row is one GOOSE message, enriched with the SV it relates to:
- SV samples and per-cycle RMS and trapezoid-area features;
- the GOOSE fields: timestamps, stNum/sqNum, cbStatus, MACs, APPID, gocbRef, datSet, goID, TTL and lengths;
- consistency features against the previous message of the same stream (stDiff, sqDiff, timestampDiff, tDiff, timeFromLastChange, ...);
- the delays;
- the `class` label.

Multi-IED runs add `iedId` before `class`.

## Reproducibility

All randomness goes through `ConfigLoader.RNG` (one generator per thread), seeded by the `randomSeed` of the action or pipeline. The same config and seed give byte-identical files on Windows, Linux and Docker. Changes to the generation must keep existing configs byte-identical unless the change is intended, and must say so when they don't.

Known quirks, kept because fixing them would change the bytes of published datasets:
- `CSVWritter.processDatasetWithAttachedSv` skips the first queued message.
- `ProgrammableCreatorC` emits N+1 messages.
- In the default `DECIMATED` SV mode, the SV time restarts at every electrical-source file, so most rows of a long run share the last SV snapshot. The opt-in shared fault schedule (below) generates a continuous SV timeline instead.

## HTTP API (`serve`)

`api/Server` starts the endpoints listed in the [root README](../README.md#backend-api): catalog, runs, configs and artifacts.

A run (`POST /api/runs`) is validated by `RunSpecValidator`, turned into action configs by `RunPlanner` and executed step by step in child JVMs by `RunManager`. Options:
- `-Dereno.api.port` and `-Dereno.api.workers`;
- `-Dereno.runner.jvmArgs` (for example `-Xmx8g`);
- `ERENO_API_TOKEN` and `ERENO_API_CORS_ORIGIN`.

### Several IEDs

A run spec may list several IEDs (`ieds[]`). Each attack names the IEDs it targets.
- Each IED is generated on its own: benign traffic plus its attacks, in `runs/{id}/ieds/NN_name/`.
- IED 0 uses the run seed. The others get a seed derived from it (see `RunPlanner.iedSeed`).
- A final `merge_ied_datasets` step joins the datasets by GOOSE timestamp.
- Consistency features are computed per IED before the merge and never recomputed afterwards.
- A run with one IED keeps the original two steps and bytes.

### Shared fault schedule

With `benign.eventSchedule = "shared"` (the default is `"independent"`), the whole substation shares one fault schedule. The planner draws it from the run seed and stores it in `runs/{id}/schedule.json`:

- **SV:** it shows a fault only in the scheduled seconds and steady state elsewhere, with time that only moves forward.
- **IED roles:** each IED reacts according to `ieds[].reaction.role`. Its one GOOSE boolean then stands for a specific signal:

  | Role | Signal |
  |---|---|
  | `line-primary`, `line-remote` | trip |
  | `backup` | pickup |
  | `breaker-failure` | breaker-failure trip |
  | `bus` | latched bus trip |
  | `bcu` | breaker open |
  | `recloser` | reclose in progress |
  | `legacy` | the original behaviour |

- **Timing:** breaker opening is anchored on the fault clearing measured in each electrical source (`SvFaultProfile`). Role and substation timings are `[min, max]` ranges, listed with their sources in `GET /api/catalog` (`ReactionModel`). Breaker failure is drawn per fault: the breaker stays closed, the reclose is blocked and the bus locks out.

## Tests

```bash
mvn test                          # JUnit 5, including real small generations through the API
mvn -Dtest=EventScheduleTest test # one class
```

`SingleIedBaselineTest` pins the bytes of a one-IED run. Run it whenever the generation code changes.

## Other folders

- `electrical-sources/res{10,50,100}/`: power-system simulations of a fault (10, 50 and 100 Ω fault resistance), one second each. They are versioned data; do not edit them.
- `tools/`: Python scripts for the comprehensive evaluation (config generation, permutation tests, histograms).
- `SingleSource`, `MultiSource`, `scenarios/` and `evaluation/{DatasetEval,VagnerEval}` are legacy entry points outside the `ActionRunner` flow.
