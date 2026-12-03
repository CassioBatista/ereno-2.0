# ERENO UI

The web interface of ERENO 2.0: a wizard that describes a substation dataset, sends it to the [ERENO API](../api/) to be generated, and lists the runs so their files can be downloaded.

React 19, TypeScript, Vite, Tailwind 4 and react-router. Firebase is optional and only provides Google login and a personal preset library.

## Run

The usual way is `./dev.ps1` or `./dev.sh` at the repository root. They start the backend and this UI together; see the [root README](../README.md). To run the UI alone against a backend that is already up:

```bash
npm install
npm run dev        # http://localhost:5173
```

Configuration goes in `app/.env` (copy [`.env.example`](.env.example)). Every variable is optional:
- `VITE_API_URL`: backend address (default `http://localhost:8080`).
- `VITE_API_TOKEN`: only when the backend runs with `ERENO_API_TOKEN`.
- `VITE_AUTH_ENABLED` and the `VITE_*` Firebase settings. Without them the UI runs in local mode: no login, and drafts are only kept in the browser.

## Scripts

```bash
npm test           # vitest: run-spec builder and run sheet
npm run lint       # eslint
npm run build      # type check + production build into dist/
npm run preview    # serve the production build
```

## What the wizard does

| Route | Step | What it sets |
|---|---|---|
| `/ied` | IED | One tab per IED (up to 16): name, gocbRef, datSet and timing. New IEDs get a unique identity |
| `/goose` | GOOSE flow | Per IED: goID, source and destination MACs, EtherType, APPID, TPID and flags |
| `/benign` | Benign traffic | Message count, fault probability, fault schedule (independent or shared by the substation), electrical sources and SV strategy. With a shared schedule: substation timings and each IED's role |
| `/attacks` | Attacks | Attacks from the backend templates, their parameters and target IEDs |
| `/generate` | Generate | Name, seed, format, dataset structure and presets; submits the run |
| `/runs`, `/runs/:id` | Runs | Queue and history, live log, planned segments, file downloads, re-run and load into the wizard |

The forms come from `GET /api/catalog`, which reads the core's own templates and defaults (attack templates, electrical-source folders, IED roles). The UI therefore follows the backend without hardcoded attack lists. The backend validates the run and returns errors per field; the UI shows each error on the step that owns it.

## Code map

- `src/run/runDraft.ts`: pure logic. It builds a draft from the catalog, adds and removes IEDs, builds the `POST /api/runs` body, rebuilds a draft from a past run and maps backend errors to steps. It has tests in `runDraft.test.ts`.
- `src/run/runSheet.ts`: the run sheet shown beside each step (the planned segments per IED). It has tests.
- `src/context/runDraftContext.tsx`: the draft, the catalog and the validation errors, kept in `localStorage` per browser.
- `src/context/authContext.tsx` and `src/services/presetService.ts`: optional Firebase login and presets.
- `src/services/api.ts`: the HTTP client for the ERENO API.
- `src/pages/`: one folder per step plus `Runs/` and `Login/`.
- `src/components/`: shared fields, nameplates and the wizard layout.
- `src/types/run.ts`: types shared with the API.

The visual language (substation panel nameplates) is described in [`DESIGN.md`](../DESIGN.md), and the product context in [`PRODUCT.md`](../PRODUCT.md).
