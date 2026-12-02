---
version: 1
slug: "app-src-app-tsx"
primary_target: "app/src/App.tsx"
related_targets: []
---

# ERENO UI — run wizard and runs

Scope: the whole `app/` UI (wizard steps IED Config, GOOSE Flow, Benign Traffic, Attacks, Generate; Runs list and run page; login). Mode: Operate.

Audience and job: IEC 61850 researchers (the ERENO group and external groups) configure IEDs, GOOSE flow, benign traffic and attack segments, then generate a reproducible CSV/ARFF dataset and follow the run.

Constraints: English UI copy; presentation only, `run/runDraft.ts`, the draft context, validation paths and the API stay as they are; standard web controls.

## Direction contract

THESIS: The ERENO UI owns a substation panel's labelling discipline: every IED and every run segment is an engraved nameplate whose laminate colour states its role. It refuses the generic white-card SaaS wizard with a blue accent and a top stepper.

OWN-WORLD: RAL 7035 panel grey ground, laminate black rail and plates with engraved off-white caps (Barlow Condensed, tracked), Barlow for UI text, JetBrains Mono for identifiers and figures. Roles: laminate blue = benign / primary action, signal red = attack, yellow = warning, green = finished, grey = queued or running. One error mark everywhere: a red pip plus a red hairline outline on the element that owns the problem. Hairline grey borders, 2–4 px radii, no shadows beyond a plate's inset bevel.

STORY: The researcher sees at once which IEDs exist, what each one publishes and which segments the dataset will hold; every edit redraws the run sheet; problems show on the plate and step that own them; generating leads to a run page that reads the same plates.

FIRST VIEWPORT: Left 232 px black rail: ERENO 2.0 plate, five numbered steps and Runs (presets live in Generate, only when sign-in is on). Centre: step title, IED tabs, the selected IED's nameplate (name, APPID, destination MAC), fields grouped Identity / Timing / Counters, Next as the blue primary bottom-right. Right run sheet (360 px, 400 px from 2xl so the work area keeps three fields per row): run name, open errors first because they block generation, then seed, format, IED count, one lane per IED of benign and attack plates, a right-aligned tabular segment list summing to the message total. The footer with Next stays pinned to the bottom of the viewport.

FORM: Panel Nameplates, position 3 of my ordered list (engraved relay-panel labels). seed:4163eb5d71cf5522. Raises: segment lengths in tabular figures visibly add to the total (j-card); one expression per state: selected, pending, disabled, error (acetate manual); one stable code per artifact used as its handle (catalog sleeve); every edit redraws the run sheet with the changed value read out (variable specimen).

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
