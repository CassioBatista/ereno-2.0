---
name: ERENO 2.0
description: Synthetic IEC 61850 GOOSE + SV dataset generator, labelled like a substation relay panel.
colors:
  panel-grey: "#cbd0cc"
  sheet-grey: "#dde1de"
  field-white: "#ffffff"
  hairline: "#b2b8b4"
  hairline-strong: "#8e9590"
  ink: "#1c1c1a"
  ink-2: "#343a36"
  muted: "#474d49"
  laminate-black: "#1c1c1a"
  laminate-raised: "#2c2c29"
  laminate-line: "#3d3d39"
  laminate-idle: "#55554f"
  engrave: "#f4f4f0"
  engrave-dim: "#a8a8a0"
  benign-blue: "#1f4e8c"
  benign-blue-deep: "#173c6c"
  benign-tint: "#dde6f2"
  attack-red: "#b3201f"
  attack-red-deep: "#8e1918"
  attack-tint: "#f7e4e3"
  warn-yellow: "#e2b007"
  warn-ink: "#5e4700"
  warn-tint: "#faf0cc"
  ok-green: "#1e6b3a"
  ok-tint: "#dcefe2"
typography:
  display:
    fontFamily: "Barlow Condensed, Barlow, system-ui, sans-serif"
    fontSize: "30px"
    fontWeight: 700
    lineHeight: 1.25
    letterSpacing: "0.06em"
  headline:
    fontFamily: "Barlow Condensed, Barlow, system-ui, sans-serif"
    fontSize: "20px"
    fontWeight: 700
    letterSpacing: "0.1em"
  title:
    fontFamily: "Barlow, system-ui, sans-serif"
    fontSize: "15px"
    fontWeight: 600
  body:
    fontFamily: "Barlow, system-ui, sans-serif"
    fontSize: "15px"
    fontWeight: 400
    lineHeight: 1.45
  body-small:
    fontFamily: "Barlow, system-ui, sans-serif"
    fontSize: "13px"
    fontWeight: 500
  plate:
    fontFamily: "Barlow Condensed, Barlow, system-ui, sans-serif"
    fontSize: "13px"
    fontWeight: 600
    lineHeight: "20px"
    letterSpacing: "0.08em"
  label:
    fontFamily: "Barlow Condensed, Barlow, system-ui, sans-serif"
    fontSize: "11px"
    fontWeight: 500
    letterSpacing: "0.12em"
  figures:
    fontFamily: "JetBrains Mono, ui-monospace, Consolas, monospace"
    fontSize: "13px"
    fontWeight: 400
    fontFeature: "tnum"
rounded:
  meter: "1px"
  control: "2px"
  plate: "3px"
spacing:
  xs: "4px"
  sm: "8px"
  md: "12px"
  lg: "16px"
  xl: "20px"
  gutter: "32px"
  gutter-wide: "40px"
components:
  button-primary:
    backgroundColor: "{colors.benign-blue}"
    textColor: "{colors.field-white}"
    typography: "{typography.title}"
    rounded: "{rounded.control}"
    padding: "0 16px"
    height: "36px"
  button-primary-hover:
    backgroundColor: "{colors.benign-blue-deep}"
  button-ghost:
    backgroundColor: "{colors.sheet-grey}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "0 16px"
    height: "36px"
  button-ghost-hover:
    backgroundColor: "{colors.field-white}"
  button-danger:
    backgroundColor: "transparent"
    textColor: "{colors.attack-red-deep}"
    rounded: "{rounded.control}"
    padding: "0 16px"
    height: "36px"
  button-danger-hover:
    backgroundColor: "{colors.attack-tint}"
  button-small:
    padding: "0 10px"
    height: "30px"
  input:
    backgroundColor: "{colors.field-white}"
    textColor: "{colors.ink}"
    rounded: "{rounded.control}"
    padding: "0 10px"
    height: "36px"
  plate-ied:
    backgroundColor: "{colors.laminate-black}"
    textColor: "{colors.engrave}"
    typography: "{typography.plate}"
    rounded: "{rounded.plate}"
    padding: "2px 8px"
  plate-benign:
    backgroundColor: "{colors.benign-blue}"
    textColor: "{colors.engrave}"
    rounded: "{rounded.plate}"
  plate-attack:
    backgroundColor: "{colors.attack-red}"
    textColor: "{colors.engrave}"
    rounded: "{rounded.plate}"
  plate-warn:
    backgroundColor: "{colors.warn-yellow}"
    textColor: "{colors.ink}"
    rounded: "{rounded.plate}"
  plate-ok:
    backgroundColor: "{colors.ok-green}"
    textColor: "{colors.engrave}"
    rounded: "{rounded.plate}"
  plate-idle:
    backgroundColor: "{colors.laminate-idle}"
    textColor: "{colors.engrave}"
    rounded: "{rounded.plate}"
  field-group:
    backgroundColor: "{colors.sheet-grey}"
    rounded: "{rounded.plate}"
    padding: "20px"
  rail-item-active:
    backgroundColor: "{colors.engrave}"
    textColor: "{colors.ink}"
    rounded: "{rounded.plate}"
    padding: "8px 10px"
---

# Design System: ERENO 2.0

## Overview

**Creative North Star: "Panel Nameplates"**

The UI borrows a substation relay panel's labelling discipline. The ground is panel grey (RAL 7035 territory), the navigation rail is black laminate, and everything that names a thing in the dataset (an IED, a segment, a run state) is an engraved laminate plate: condensed, tracked capitals cut into a coloured face with a slight inset bevel. The plate's laminate colour states its role, so colour is a vocabulary, not decoration: blue is benign traffic and the primary action, red is attack and error, yellow is warning, green is finished, grey is queued or running, black is an IED.

Density is that of an engineering tool for domain experts: 15px body, 13px fields, identifiers and every figure set in a tabular monospace so seeds, MACs, APPIDs and message counts read exactly and align in columns. Surfaces are flat panels separated by grey hairlines; the only depth is the plate's inset bevel. The run sheet on the right redraws on every edit and reads out the changed value for a moment, so the researcher always sees what will be generated before generating it.

The world refuses the generic white-card SaaS wizard with a blue accent and a top stepper: no white cards floating on drop shadows, no pill buttons, no stepper bar across the top.

**Key Characteristics:**
- Panel grey ground, black laminate rail, engraved plates whose colour states a role.
- Three faces with fixed jobs: Barlow Condensed engraves, Barlow explains, JetBrains Mono carries figures and identifiers.
- Hairline borders and 1-3px radii; flat panels; the plate bevel is the only depth.
- One error expression everywhere: a red hairline outline plus a red pip on the element that owns the problem.
- A live run sheet whose changed values read out with a brief highlight.

## Colors

A cool industrial grey field carrying a small set of laminate colours, each of which means exactly one thing.

### Primary
- **Laminate Benign Blue** (benign-blue, deep, tint): benign segments, the primary button ("Next", "Generate"), links, focus outlines and the input focus ring. The deep shade is the pressed or hovered face and the plate edge; the tint is the focus halo and text selection.

### Secondary
- **Signal Attack Red** (attack-red, deep, tint): attack segments, failed runs, the danger button, every error. Deep red is error text and attack codes in tables; the tint fills the error callout and the open-errors block of the run sheet.

### Tertiary
- **Warning Yellow** (warn-yellow, warn-ink, warn-tint): warnings (catalog unreachable), cancelled runs, the running pulse dot. Text on yellow is always warn-ink or ink, never white.
- **Finished Green** (ok-green, ok-tint): succeeded runs and completed step-meter cells. Nothing else.

### Neutral
- **Panel Grey** (panel-grey): the page ground and the sticky footer.
- **Sheet Grey** (sheet-grey): field groups, the run sheet column, ghost buttons.
- **Field White** (field-white): input faces only; white is where you type.
- **Hairline / Hairline Strong** (hairline, hairline-strong): dividers and group borders; input and ghost-button strokes.
- **Ink, Ink 2, Muted** (ink, ink-2, muted): primary text, secondary text (field labels, subtitles), hints and table heads.
- **Laminate Black, Raised, Line** (laminate-black, laminate-raised, laminate-line): the rail, IED plates, rail hover face, rail dividers and plate screw dots.
- **Laminate Idle** (laminate-idle): queued and running run-state plates.
- **Engrave / Engrave Dim** (engrave, engrave-dim): lettering cut into laminate; dim for plate labels and inactive rail items.

### Named Rules
**The Laminate Means Something Rule.** A laminate colour on a plate is a role, never a decoration: blue = benign or primary, red = attack or error, yellow = warning, green = finished, grey = queued or running, black = IED. A new surface that needs a colour for emphasis uses ink weight, not a laminate.

**The White Is For Typing Rule.** Pure white appears only on input faces (and as the ghost-button hover). Containers are sheet grey on panel grey.

## Typography

**Display Font:** Barlow Condensed (with Barlow, system-ui)
**Body Font:** Barlow (with system-ui)
**Label/Mono Font:** JetBrains Mono (with ui-monospace, Consolas)

**Character:** Condensed, tracked capitals do the engraving; plain Barlow carries every sentence; a tabular mono makes identifiers and counts exact and column-aligned. All three are self-hosted through @fontsource.

### Hierarchy
- **Display** (700, 30px, 1.25, 0.06em, uppercase): step and page titles ("IED Configuration", "Runs"). The selected IED's nameplate engraves its name at the same size with wider tracking (0.12em); the brand plate runs 22-26px in the rail and 34px on sign-in, tracked 0.14em.
- **Headline** (700, 20px, 0.1em, uppercase): the "Run sheet" heading.
- **Title** (600, 15px, Barlow): field-group titles; the attack editor's heading runs at 16px.
- **Body** (400, 15px, 1.45): subtitles and prose; 13-13.5px for callouts and the run-sheet notes (12.5px).
- **Body Small** (500, 13px): field labels in ink-2; hints and validation messages at 12px below the field.
- **Plate** (600, 13px, 20px line, 0.08em, uppercase): nameplates, IED tabs (14px, 0.1em), rail items (15px, 0.07em), segment codes inside lane plates (12px).
- **Label** (500, 11px, 0.12-0.16em, uppercase): the key above a value (Seed, APPID, Destination MAC), table heads (11.5px), and the rail's group label.
- **Figures** (400-500, 13px, tabular-nums): every identifier, seed, count, MAC and numeric input; 11-12px inside plates and tables.

### Named Rules
**The Engraved Means A Name Rule.** Condensed tracked capitals (the `.eng` lettering) are for names and keys: titles, plates, navigation, value labels, table heads. Sentences, hints and buttons stay in Barlow sentence case.

**The Figures Are Mono Rule.** Any value a researcher might copy or compare (seed, APPID, MAC, goID, gocbRef, message counts) is set in JetBrains Mono with tabular figures, and counts right-align so segment rows visibly sum to the planned total.

## Layout

A three-column instrument: a 232px black laminate rail on the left, the work area in the middle, and the run sheet on the right (360px, 400px from the 2xl breakpoint so the work area keeps three fields per row). Below lg (1024px) the rail becomes a top bar that scrolls sideways, fades its hidden edge with a 40px mask, and keeps the current step centred. The run sheet docks beside the work area from 1180px, sticky and independently scrolling at full viewport height; below 1180px it drops under the work area with a top hairline. The work area's footer, holding the previous step as a ghost button and the next step as the primary button bottom-right, is sticky to the bottom of the viewport with a hairline above it and the panel-grey ground behind it.

Spacing runs on a 4px base. Work-area gutters are 16px, 32px from sm and 40px from lg; the run sheet pads 24px when docked. Field groups pad 16-20px with 16px between groups; the run sheet stacks its blocks 20px apart; plates sit 3px apart in a lane. The header and subtitle cap at 768px wide; fields flow in a grid that holds three per row at desktop width.

## Elevation & Depth

The system is flat. Panels are separated by tone (panel grey, sheet grey, field white) and grey hairlines, never by drop shadows. The only drawn depth is the plate's bevel: a 1px inset edge in a darker shade of the laminate plus a 1px lighter line along the top, which makes a plate read as a physical engraved label rather than a coloured box.

### Shadow Vocabulary
- **Plate bevel** (`box-shadow: inset 0 0 0 1px <deep laminate>, inset 0 1px 0 0 <light laminate>`): every plate tone carries its own pair (black: #000 / #45453f).
- **Focus halo** (`box-shadow: 0 0 0 3px <tint>`): inputs on focus, benign tint normally, attack tint when invalid. Other focusable elements use a 2px benign outline offset 2px.
- **Readout flash** (`box-shadow: 0 0 0 3px warn-tint`, fading out): the transient highlight on a run-sheet value that just changed.

### Named Rules
**The Bevel Is The Only Depth Rule.** No drop shadows, no lifted cards, no hover elevation. Depth comes from the plate bevel; rings appear only as focus or readout states.

## Shapes

Hard, machined corners. Controls (buttons, inputs, IED tabs, the add-IED slot) use a 2px radius; plates, field groups, callouts and rail items use 3px; step-meter cells use 1px. Only the error pip, status dots and plate screw dots are round. Borders are 1px hairlines; a dashed hairline marks an empty slot (no segments, the "Add IED" slot in benign blue). Segment plates in a lane flex in proportion to their message count with a 34px minimum, so the lane is a to-scale bar of the dataset.

## Components

### Buttons
Squared, firm, sentence-case Barlow at 600 weight.
- **Shape:** gently squared (2px), 36px minimum height, 16px horizontal padding, 14px text, 8px gap to a 16px lucide icon.
- **Primary:** benign blue face with a deep-blue 1px border, white text; hover takes the deep blue face. One primary per view: Next or Generate, bottom-right in the sticky footer.
- **Ghost:** sheet-grey face, hairline-strong border, ink text; hover turns the face white and darkens the border. Used for Back, Retry and secondary actions.
- **Danger:** transparent with a red border and deep-red text; hover fills with attack tint. Removal and cancellation only.
- **Small / Icon:** 30px tall with 10px padding at 13px; icon buttons are 32px square.
- **Disabled:** 55% opacity, not-allowed cursor. Transitions are 120ms ease-out on colour only.

### Chips (IED tabs)
- **Style:** engraved plate lettering (14px, 0.1em) in a 2px-radius tab with a hairline border and an attached remove cell; the selected IED's tab is a black laminate plate.
- **State:** a tab whose IED has errors carries the error pip. "Add IED" is a dashed benign-blue slot that fills with benign tint on hover.

### Cards / Containers (Field groups)
- **Corner Style:** 3px.
- **Background:** sheet grey on the panel-grey ground.
- **Shadow Strategy:** none (see Elevation & Depth).
- **Border:** 1px hairline.
- **Internal Padding:** 16px, 20px from sm. A 15px semibold title, an optional 13px muted description, then fields 14px below. Groups are named by what they hold (Identity, Timing, Counters).

### Inputs / Fields
- **Style:** 36px tall, white face, 1px hairline-strong stroke, 2px radius, 10px padding. Identifiers and numbers switch to the mono face at 13px with spellcheck off. Label above in 13px medium ink-2; hint below in 12px muted.
- **Focus:** border turns benign blue with a 3px benign-tint halo; hover darkens the stroke. 120ms ease-out.
- **Error:** border turns attack red, the face warms to #fffafa, the focus halo turns attack tint, and the API's message replaces the hint in deep red 12px medium. Checkboxes are 16px with a benign accent.

### Navigation (the rail)
- **Style:** black laminate column, 232px, sticky at full height. The brand plate "ERENO 2.0" engraved at 26px, a dim engraved group label, then five numbered steps and Runs.
- **Items:** 15px engraved capitals; the step number sits in a 24px mono square with a laminate-line border. Inactive items are engrave-dim and take the raised laminate face on hover (150ms); the active item is an engraved-white plate with ink lettering and an inked number square.
- **Errors:** a step owning an invalid field gets the error outline and a pip at the right end.
- **Mobile:** below lg, a horizontally scrolling top bar with masked edges.

### Nameplate (signature)
The engraved plate, the one place laminate colour carries meaning. Inline, 3px radius, 2px by 8px padding, 13px engraved 600 caps, the bevel of its tone. Tones: IED (black), benign (blue), attack (red), warn (yellow with ink lettering), ok (green), idle (grey). Run states map to them: queued and running are idle (running adds a pulsing yellow dot), done is ok, failed is attack, cancelled is warn. The selected IED is a large plate (30px name, mono "stream n of m", engraved keys over mono values for APPID, destination MAC and goID, two laminate screw dots at its ends).

### Run sheet (signature)
The live specification on sheet grey: the engraved heading and run name, then open errors first in an attack-tint block linking to the owning step and IED, then a two-column key/value grid (seed, format, IED count, labels), then one lane per IED (its nameplate and message count over a to-scale row of benign and attack segment plates showing code and count), then a segment table with right-aligned mono counts and a "Planned messages" total. The same lanes and table render on the run page.

### Readout
A value that just changed flashes: the warn tint fills behind it and a 3px ring of the same tint fades to transparent over 900ms on cubic-bezier(0.16, 1, 0.3, 1). It runs only when the value actually changes, never on first render, and is removed under prefers-reduced-motion.

### Error mark
The single error expression: a 1px attack-red outline offset 2px (`.has-error`) on the element that owns the problem (rail step, IED tab or plate, lane nameplate), paired with a 6px round red pip (ErrorPip, 8px on the large plate) that carries the accessible label "has errors". Field-level errors use the invalid input treatment above; summaries use the error callout.

### Step meter
One 8px cell per run step, 3px apart, 1px radius: done cells laminate black (all green once the run succeeds), the running cell pulsing, the failed cell red, pending cells hairline grey.

## Do's and Don'ts

### Do:
- **Do** name every dataset entity with a Nameplate in the tone of its role, and keep the tone-to-role mapping exact (blue benign, red attack, yellow warning, green finished, grey queued or running, black IED).
- **Do** set identifiers, seeds and counts in JetBrains Mono with tabular figures, right-aligned in columns, so segment counts visibly add to the total.
- **Do** mark a problem only with the red hairline outline plus the red pip on the element that owns it, and list open errors first in the run sheet.
- **Do** keep one blue primary button per view, bottom-right in the sticky footer.
- **Do** separate surfaces with tone and 1px hairlines, using 2px radii for controls and 3px for plates and groups.
- **Do** wrap transient motion in prefers-reduced-motion; motion here is 120-150ms colour transitions, the 900ms readout and the 1.4s running pulse.

### Don't:
- **Don't** build the generic white-card SaaS wizard: no white cards floating on drop shadows, no blue-accent-on-white palette, no stepper bar across the top.
- **Don't** add drop shadows or hover lift; the plate's inset bevel is the only depth.
- **Don't** use a laminate colour for emphasis or decoration; red appears only for attacks, errors and destructive actions.
- **Don't** invent a second error style (red text banners, shaking fields, error icons on plates).
- **Don't** set sentences, hints or button labels in engraved capitals, or identifiers in the proportional face.
- **Don't** put white text on yellow; warning plates and callouts use ink or warn-ink.
