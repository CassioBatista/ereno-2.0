import WizardLayout from '../../components/layout/WizardLayout';
import { CheckboxField, ErrorList, FieldGroup, TextField } from '../../components/common/Fields';
import { useRunDraft } from '../../context/runDraftContext';
import { errorAt, errorsFor, updateIed } from '../../run/runDraft';
import type { GooseFlow } from '../../types/run';
import IedTabs from '../IedConfig/IedTabs';
import IedPlate from '../IedConfig/IedPlate';

type TextKey = 'goID' | 'ethSrc' | 'ethDst' | 'ethType' | 'gooseAppid' | 'TPID';
type FlagKey = 'ndsCom' | 'test' | 'cbstatus';
type Field = { key: TextKey; label: string; hint?: string };

const GOOSE: Field[] = [
  { key: 'goID', label: 'GoID' },
  { key: 'gooseAppid', label: 'GOOSE APPID', hint: 'e.g. 0x00003001, unique per IED' },
];
const ETHERNET: Field[] = [
  { key: 'ethSrc', label: 'Source MAC', hint: "The IED's own MAC, e.g. 02:00:00:00:00:01" },
  { key: 'ethDst', label: 'Destination MAC', hint: 'GOOSE multicast, 01:0c:cd:01:xx:xx' },
  { key: 'ethType', label: 'EtherType', hint: 'GOOSE is 0x88B8' },
  { key: 'TPID', label: 'TPID', hint: 'VLAN tag, 0x8100' },
];
const FLAGS: { key: FlagKey; label: string; hint: string }[] = [
  { key: 'ndsCom', label: 'ndsCom', hint: 'Needs commissioning' },
  { key: 'test', label: 'Test', hint: 'Messages flagged as test' },
  { key: 'cbstatus', label: 'Initial cbStatus', hint: 'Breaker status at the start' },
];

export default function GooseStep() {
  const { draft, update, errors, selectedIed } = useRunDraft();
  const index = Math.max(0, draft.ieds.findIndex(i => i.key === selectedIed));
  const ied = draft.ieds[index];
  const prefix = `ieds[${index}].`;
  const set = <K extends keyof GooseFlow>(key: K, value: GooseFlow[K]) =>
    update(d => updateIed(d, ied.key, i => ({ ...i, gooseFlow: { ...i.gooseFlow, [key]: value } })));
  const field = (f: Field) => (
    <TextField key={f.key} label={f.label} hint={f.hint} mono value={ied.gooseFlow[f.key]}
      error={errorAt(errors, `${prefix}gooseFlow.${f.key}`)} onChange={v => set(f.key, v)} />
  );

  return (
    <WizardLayout step="goose" title="GOOSE Flow"
      subtitle="Ethernet and GOOSE header fields of each IED's published flow.">
      <IedTabs />
      <IedPlate ied={ied} index={index} count={draft.ieds.length} hasErrors={errorsFor(errors, `ieds[${index}]`).length > 0} />
      <ErrorList errors={errorsFor(errors, `${prefix}gooseFlow`)} />
      <FieldGroup title="GOOSE control block">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2">{GOOSE.map(field)}</div>
      </FieldGroup>
      <FieldGroup title="Ethernet frame">
        <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 2xl:grid-cols-4">{ETHERNET.map(field)}</div>
      </FieldGroup>
      <FieldGroup title="Flags">
        <div className="flex flex-wrap gap-x-10 gap-y-3">
          {FLAGS.map(f => (
            <CheckboxField key={f.key} label={f.label} hint={f.hint} checked={ied.gooseFlow[f.key]} onChange={v => set(f.key, v)} />
          ))}
        </div>
      </FieldGroup>
    </WizardLayout>
  );
}
