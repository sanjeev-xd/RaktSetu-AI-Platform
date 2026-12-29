import AiIntelligencePanel from './AiIntelligencePanel';
import { useEffect, useState, type FormEvent } from 'react';
import { ConfirmationModal, EmptyState, ErrorState, LoadingSkeleton, Modal, StatusBadge } from '../components/ui';
import { aiAdminService } from '../services/aiAdminService';
import { apiErrorMessage } from '../services/apiErrors';
import type {
  AiModel, AiModelMetric, AiModelStatus, AiModelType, AiPredictionLog, AiPredictionType,
  AiTrainingCompletionStatus, AiTrainingEvaluationSummary, AiTrainingRun, AiTrainingStatus,
  CompleteAiTrainingRunRequest, CreateAiModelMetricRequest, RegisterAiModelRequest,
  UpdateAiModelRequest,
} from '../services/aiAdminTypes';

type Section = 'models' | 'metrics' | 'predictions' | 'training' | 'intelligence';
type ModelForm = {
  modelName: string;
  modelType: AiModelType;
  modelVersion: string;
  framework: string;
  description: string;
  artifactLocation: string;
};
type MetricForm = {
  accuracy: string;
  precisionScore: string;
  recall: string;
  f1Score: string;
  meanAbsoluteError: string;
  rootMeanSquaredError: string;
  evaluationDatasetSize: string;
  evaluationTimestamp: string;
};

const PAGE_SIZE = 10;
const MODEL_TYPES: AiModelType[] = ['DONOR_RESPONSE', 'BLOOD_DEMAND_FORECAST'];
const MODEL_STATUSES: AiModelStatus[] = ['REGISTERED', 'TRAINING', 'ACTIVE', 'INACTIVE', 'FAILED'];
const PREDICTION_TYPES: AiPredictionType[] = ['DONOR_RESPONSE', 'BLOOD_DEMAND_FORECAST'];
const TRAINING_STATUSES: AiTrainingStatus[] = ['TRAINING', 'SUCCEEDED', 'INSUFFICIENT_DATA', 'FAILED', 'CANCELLED'];
const TERMINAL_STATUSES: AiTrainingCompletionStatus[] = ['SUCCEEDED', 'INSUFFICIENT_DATA', 'FAILED', 'CANCELLED'];
const METRIC_FIELDS: { key: keyof Omit<MetricForm, 'evaluationDatasetSize' | 'evaluationTimestamp'>; label: string; rate: boolean }[] = [
  { key: 'accuracy', label: 'Accuracy', rate: true },
  { key: 'precisionScore', label: 'Precision', rate: true },
  { key: 'recall', label: 'Recall', rate: true },
  { key: 'f1Score', label: 'F1', rate: true },
  { key: 'meanAbsoluteError', label: 'MAE', rate: false },
  { key: 'rootMeanSquaredError', label: 'RMSE', rate: false },
];
const SUMMARY_FIELDS: { key: keyof AiTrainingEvaluationSummary; label: string }[] = [
  { key: 'accuracy', label: 'Accuracy' }, { key: 'precision', label: 'Precision' },
  { key: 'recall', label: 'Recall' }, { key: 'f1Score', label: 'F1' },
  { key: 'mae', label: 'MAE' }, { key: 'rmse', label: 'RMSE' },
];

const emptyModelForm = (): ModelForm => ({
  modelName: '', modelType: 'DONOR_RESPONSE', modelVersion: '', framework: '', description: '', artifactLocation: '',
});
const emptyMetricForm = (): MetricForm => ({
  accuracy: '', precisionScore: '', recall: '', f1Score: '', meanAbsoluteError: '',
  rootMeanSquaredError: '', evaluationDatasetSize: '', evaluationTimestamp: '',
});
const localDateTimeToInstant = (value: string) => value ? new Date(value).toISOString() : undefined;
const showDate = (value: string | null | undefined) => value ? new Date(value).toLocaleString() : '—';
const showValue = (value: number | null | undefined) => value === null || value === undefined ? '—' : value;
const humanize = (value: string) => value.split('_').join(' ').toLowerCase().replace(/\b\w/g, (letter: string) => letter.toUpperCase());

function Pager({ page, pages, loading, onPage }: { page: number; pages: number; loading: boolean; onPage: (value: number) => void }) {
  return <div className="mt-3 flex items-center justify-end gap-2">
    <button className="btn-s" disabled={page <= 0 || loading} onClick={() => onPage(page - 1)}>Previous</button>
    <span className="text-sm">Page {page + 1} of {Math.max(1, pages)}</span>
    <button className="btn-s" disabled={loading || page + 1 >= pages} onClick={() => onPage(page + 1)}>Next</button>
  </div>;
}

function SectionError({ error, retry }: { error: string; retry: () => void }) {
  return error ? <ErrorState body={error} retry={retry}/> : null;
}

const pilot = import.meta.env?.MODE === 'pilot';

export default function AdminAI() {
  const [section, setSection] = useState<Section>('models');
  const [notice, setNotice] = useState('');
  const [selectedModel, setSelectedModel] = useState<AiModel | null>(null);

  const [models, setModels] = useState<AiModel[]>([]);
  const [modelPage, setModelPage] = useState(0);
  const [modelPages, setModelPages] = useState(0);
  const [modelTypeFilter, setModelTypeFilter] = useState<AiModelType | ''>('');
  const [modelStatusFilter, setModelStatusFilter] = useState<AiModelStatus | ''>('');
  const [modelsLoading, setModelsLoading] = useState(true);
  const [modelsError, setModelsError] = useState('');
  const [modelRefreshError, setModelRefreshError] = useState('');
  const [modelFormOpen, setModelFormOpen] = useState(false);
  const [editingModel, setEditingModel] = useState<AiModel | null>(null);
  const [modelForm, setModelForm] = useState<ModelForm>(emptyModelForm);
  const [modelFormError, setModelFormError] = useState('');
  const [modelSaving, setModelSaving] = useState(false);
  const [statusTarget, setStatusTarget] = useState<{ model: AiModel; activate: boolean } | null>(null);
  const [modelDetails, setModelDetails] = useState<AiModel | null>(null);
  const [detailsLoading, setDetailsLoading] = useState(false);

  const loadModels = async () => {
    setModelsLoading(true);
    setModelsError('');
    try {
      const result = await aiAdminService.listModels({
        page: modelPage, size: PAGE_SIZE,
        type: modelTypeFilter || undefined, status: modelStatusFilter || undefined,
      });
      setModels(result.content);
      setModelPages(result.totalPages);
      setSelectedModel(current => current ? result.content.find(item => item.id === current.id) ?? current : null);
      setModelRefreshError('');
    } catch (error) {
      setModelsError(apiErrorMessage(error));
    } finally {
      setModelsLoading(false);
    }
  };

  const refreshModelList = async (
    requestedPage: number,
    typeFilter: AiModelType | '' = modelTypeFilter,
    statusFilter: AiModelStatus | '' = modelStatusFilter,
  ) => {
    setModelsLoading(true);
    setModelRefreshError('');
    try {
      const result = await aiAdminService.listModels({
        page: requestedPage, size: PAGE_SIZE,
        type: typeFilter || undefined, status: statusFilter || undefined,
      });
      setModels(result.content);
      setModelPages(result.totalPages);
      setModelPage(result.page);
      setSelectedModel(current => current ? result.content.find(item => item.id === current.id) ?? current : null);
    } catch (error) {
      setModelRefreshError(apiErrorMessage(error));
    } finally {
      setModelsLoading(false);
    }
  };

  useEffect(() => { void loadModels(); }, [modelPage, modelTypeFilter, modelStatusFilter]);

  const openNewModel = () => {
    setEditingModel(null);
    setModelForm(emptyModelForm());
    setModelFormError('');
    setModelFormOpen(true);
  };

  const openEditModel = (model: AiModel) => {
    setEditingModel(model);
    setModelForm({
      modelName: model.modelName, modelType: model.modelType, modelVersion: model.modelVersion,
      framework: model.framework, description: model.description ?? '', artifactLocation: model.artifactLocation ?? '',
    });
    setModelFormError('');
    setModelFormOpen(true);
  };

  const saveModel = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    setModelFormError('');
    setModelSaving(true);
    const optionalText = (value: string) => value.trim() || null;
    const wasEditing = editingModel !== null;
    try {
      if (editingModel) {
        const request: UpdateAiModelRequest = {
          modelName: modelForm.modelName.trim(), framework: modelForm.framework.trim(),
          description: optionalText(modelForm.description), artifactLocation: optionalText(modelForm.artifactLocation),
        };
        const saved = await aiAdminService.updateModel(editingModel.id, request);
        setSelectedModel(saved);
        setModelDetails(saved);
        setNotice('Model metadata updated.');
      } else {
        const request: RegisterAiModelRequest = {
          modelName: modelForm.modelName.trim(), modelType: modelForm.modelType,
          modelVersion: modelForm.modelVersion.trim(), framework: modelForm.framework.trim(),
          description: optionalText(modelForm.description), artifactLocation: optionalText(modelForm.artifactLocation),
        };
        const saved = await aiAdminService.registerModel(request);
        setSelectedModel(saved);
        setModelDetails(saved);
        setNotice('Model registered. Registration does not activate the model.');
      }
    } catch (error) {
      setModelFormError(apiErrorMessage(error));
      setModelSaving(false);
      return;
    }

    setModelFormOpen(false);
    setModelFormError('');
    const pageToRefresh = wasEditing ? modelPage : 0;
    if (!wasEditing) {
      setModelTypeFilter('');
      setModelStatusFilter('');
      setModelPage(0);
    }
    await refreshModelList(pageToRefresh, wasEditing ? modelTypeFilter : '', wasEditing ? modelStatusFilter : '');
    setModelSaving(false);
  };

  const viewModelDetails = async (model: AiModel) => {
    setDetailsLoading(true);
    setModelsError('');
    try {
      const detail = await aiAdminService.getModel(model.id);
      setModelDetails(detail);
      setSelectedModel(detail);
    } catch (error) {
      setModelsError(apiErrorMessage(error));
    } finally {
      setDetailsLoading(false);
    }
  };

  const updateModelStatus = async () => {
    if (!statusTarget) return;
    setModelsError('');
    try {
      const updated = statusTarget.activate
        ? await aiAdminService.activateModel(statusTarget.model.id)
        : await aiAdminService.deactivateModel(statusTarget.model.id);
      setNotice(`Model ${statusTarget.activate ? 'activated' : 'deactivated'}.`);
      setSelectedModel(updated);
      setModelDetails(updated);
      setStatusTarget(null);
      await loadModels();
    } catch (error) {
      setModelsError(apiErrorMessage(error));
      setStatusTarget(null);
    }
  };

  const changeSection = (next: Section) => {
    setNotice('');
    setSection(next);
  };

  return <div className="max-w-6xl">
    {pilot && <p role="note" className="mb-4 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">
      Pilot AI registry is read-only. Experimental assessments use fixed synthetic examples only.
      Trained inference, model activation and training on participant records are disabled.
    </p>}
    <div className="mb-5 flex flex-wrap items-start justify-between gap-3">
      <div><h1 className="text-3xl font-semibold">AI administration</h1><p className="mt-1 text-sm text-navy/60">Manage registered models and review saved evaluation and run records.</p></div>
      {!pilot && section === 'models' && <button className="btn-p" onClick={openNewModel}>Register model</button>}
    </div>
    {notice && <p role="status" className="mb-4 rounded-lg bg-green-50 p-3 text-sm text-green-800">{notice}</p>}
    <div className="mb-5 flex gap-2 overflow-x-auto border-b border-navy/10 pb-2" role="tablist" aria-label="AI administration sections">
      {([['models', 'AI Models'], ['metrics', 'Model Metrics'], ['predictions', 'Prediction Logs'], ['training', 'Training Runs'], ['intelligence', 'Experimental Intelligence']] as const).map(([id, label]) =>
        <button key={id} role="tab" aria-selected={section === id} className={`shrink-0 rounded-lg px-3 py-2 text-sm ${section === id ? 'bg-red-50 font-medium text-red' : 'text-navy/70 hover:bg-navy/5'}`} onClick={() => changeSection(id)}>{label}</button>)}
    </div>

    {section === 'models' && <section aria-label="AI Models">
      <div className="mb-3 flex flex-wrap gap-2">
        <select className="inp max-w-64" aria-label="Filter models by type" value={modelTypeFilter} onChange={event => { setModelPage(0); setModelTypeFilter(event.target.value as AiModelType | ''); }}>
          <option value="">All model types</option>{MODEL_TYPES.map(type => <option key={type} value={type}>{humanize(type)}</option>)}
        </select>
        <select className="inp max-w-56" aria-label="Filter models by status" value={modelStatusFilter} onChange={event => { setModelPage(0); setModelStatusFilter(event.target.value as AiModelStatus | ''); }}>
          <option value="">All statuses</option>{MODEL_STATUSES.map(status => <option key={status} value={status}>{humanize(status)}</option>)}
        </select>
        <button className="btn-s" disabled={modelsLoading} onClick={() => void loadModels()}>Refresh</button>
      </div>
      <SectionError error={modelsError} retry={() => void loadModels()}/>
      {modelRefreshError && <ErrorState body={`The model was saved, but the list could not be refreshed: ${modelRefreshError}`} retry={() => void refreshModelList(modelPage)}/>}
      {modelsLoading ? <LoadingSkeleton n={2}/> : models.length === 0 ? <EmptyState title="No AI models registered" body="The registry is empty or no models match these filters. Register a model to begin tracking it."/> :
        <div className="card overflow-x-auto"><table className="w-full min-w-[780px] text-left text-sm">
          <thead><tr className="border-b border-navy/10">{['Model', 'Type', 'Version', 'Framework', 'Status', 'Actions'].map(label => <th key={label} className="p-2 font-medium">{label}</th>)}</tr></thead>
          <tbody>{models.map(model => <tr key={model.id} className="border-b border-navy/5">
            <td className="p-2"><button className="font-medium text-red hover:underline" onClick={() => void viewModelDetails(model)}>{model.modelName}</button></td>
            <td className="p-2">{humanize(model.modelType)}</td><td className="p-2">{model.modelVersion}</td><td className="p-2">{model.framework}</td>
            <td className="p-2"><StatusBadge s={humanize(model.modelStatus)}/></td>
            <td className="p-2"><div className="flex flex-wrap gap-2">
              <button className="btn-s py-1" onClick={() => { setSelectedModel(model); void viewModelDetails(model); }}>Details</button>
              {!pilot && <><button className="btn-s py-1" onClick={() => openEditModel(model)}>Edit</button>
              {model.modelStatus === 'ACTIVE'
                ? <button className="btn-s py-1" onClick={() => setStatusTarget({ model, activate: false })}>Deactivate</button>
                : <button className="btn-s py-1" disabled={model.modelStatus === 'FAILED'} onClick={() => setStatusTarget({ model, activate: true })}>Activate</button>}</>}
            </div></td>
          </tr>)}</tbody>
        </table></div>}
      <Pager page={modelPage} pages={modelPages} loading={modelsLoading} onPage={setModelPage}/>

      {detailsLoading && <div className="mt-4"><LoadingSkeleton n={1}/></div>}
      {modelDetails && !detailsLoading && <article className="card mt-4">
        <div className="flex flex-wrap items-start justify-between gap-3"><div><h2 className="text-xl font-semibold">{modelDetails.modelName}</h2><p className="text-sm text-navy/60">{humanize(modelDetails.modelType)} · version {modelDetails.modelVersion}</p></div><button className="btn-s" onClick={() => { setSelectedModel(modelDetails); setNotice(`${modelDetails.modelName} selected for metrics and training-run actions.`); }}>Use selected model</button></div>
        <dl className="mt-4 grid gap-3 text-sm sm:grid-cols-2 lg:grid-cols-3">
          <Detail label="Framework" value={modelDetails.framework}/><Detail label="Status" value={humanize(modelDetails.modelStatus)}/><Detail label="Description" value={modelDetails.description || '—'}/>
          <Detail label="Artifact location" value={modelDetails.artifactLocation || '—'}/><Detail label="Created" value={showDate(modelDetails.createdAt)}/><Detail label="Last updated" value={showDate(modelDetails.updatedAt)}/><Detail label="Deployed" value={showDate(modelDetails.deploymentTimestamp)}/>
        </dl>
      </article>}
    </section>}

    {section === 'intelligence' && <AiIntelligencePanel/>}
    {section === 'metrics' && <MetricsSection selectedModel={selectedModel} onGoModels={() => changeSection('models')} onNotice={setNotice}/>}
    {section === 'predictions' && <PredictionSection models={models} onUseModel={setSelectedModel}/>}
    {section === 'training' && <TrainingSection selectedModel={selectedModel} onGoModels={() => changeSection('models')} onNotice={setNotice}/>}

    <Modal open={modelFormOpen} onClose={() => setModelFormOpen(false)} title={editingModel ? 'Edit model metadata' : 'Register AI model'}>
      <form className="space-y-3" onSubmit={event => void saveModel(event)}>
        <label className="block text-sm">Model name<input className="inp mt-1" required maxLength={120} value={modelForm.modelName} onChange={event => setModelForm({ ...modelForm, modelName: event.target.value })}/></label>
        {!editingModel && <>
          <label className="block text-sm">Model type<select className="inp mt-1" value={modelForm.modelType} onChange={event => setModelForm({ ...modelForm, modelType: event.target.value as AiModelType })}>{MODEL_TYPES.map(type => <option key={type} value={type}>{humanize(type)}</option>)}</select></label>
          <label className="block text-sm">Model version<input className="inp mt-1" required maxLength={64} value={modelForm.modelVersion} onChange={event => setModelForm({ ...modelForm, modelVersion: event.target.value })}/></label>
        </>}
        {editingModel && <p className="rounded-lg bg-navy/5 p-2 text-xs text-navy/70">Type and version are fixed for this registry record.</p>}
        <label className="block text-sm">Framework<input className="inp mt-1" required maxLength={80} value={modelForm.framework} onChange={event => setModelForm({ ...modelForm, framework: event.target.value })}/></label>
        <label className="block text-sm">Description<textarea className="inp mt-1 min-h-20" maxLength={1000} value={modelForm.description} onChange={event => setModelForm({ ...modelForm, description: event.target.value })}/></label>
        <label className="block text-sm">Artifact location<input className="inp mt-1" maxLength={500} value={modelForm.artifactLocation} onChange={event => setModelForm({ ...modelForm, artifactLocation: event.target.value })}/></label>
        {modelFormError && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red">{modelFormError}</p>}
        <div className="flex justify-end gap-2"><button type="button" className="btn-s" onClick={() => setModelFormOpen(false)}>Cancel</button><button className="btn-p" disabled={modelSaving}>{modelSaving ? 'Saving…' : editingModel ? 'Save metadata' : 'Register model'}</button></div>
      </form>
    </Modal>
    <ConfirmationModal open={!!statusTarget} title={statusTarget?.activate ? 'Activate model?' : 'Deactivate model?'} body={statusTarget ? `${statusTarget.activate ? 'Activate' : 'Deactivate'} ${statusTarget.model.modelName} version ${statusTarget.model.modelVersion}?` : ''} confirmLabel={statusTarget?.activate ? 'Activate model' : 'Deactivate model'} danger={!statusTarget?.activate} onConfirm={() => void updateModelStatus()} onClose={() => setStatusTarget(null)}/>
  </div>;
}

function Detail({ label, value }: { label: string; value: string }) {
  return <div><dt className="text-xs uppercase tracking-wide text-navy/50">{label}</dt><dd className="mt-1 break-words">{value}</dd></div>;
}

function MetricsSection({ selectedModel, onGoModels, onNotice }: { selectedModel: AiModel | null; onGoModels: () => void; onNotice: (value: string) => void }) {
  const [rows, setRows] = useState<AiModelMetric[]>([]);
  const [page, setPage] = useState(0);
  const [pages, setPages] = useState(0);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [formOpen, setFormOpen] = useState(false);
  const [form, setForm] = useState<MetricForm>(emptyMetricForm);
  const [formError, setFormError] = useState('');
  const [saving, setSaving] = useState(false);

  const load = async () => {
    if (!selectedModel) return;
    setLoading(true); setError('');
    try {
      const result = await aiAdminService.listMetrics(selectedModel.id, { page, size: PAGE_SIZE });
      setRows(result.content); setPages(result.totalPages);
    } catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setLoading(false); }
  };
  useEffect(() => { void load(); }, [selectedModel?.id, page]);

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!selectedModel) return;
    const datasetSize = Number(form.evaluationDatasetSize);
    if (!Number.isInteger(datasetSize) || datasetSize <= 0) { setFormError('Evaluation dataset size must be a positive whole number.'); return; }
    const values: Partial<Record<keyof Omit<MetricForm, 'evaluationDatasetSize' | 'evaluationTimestamp'>, number>> = {};
    for (const field of METRIC_FIELDS) {
      if (form[field.key] === '') continue;
      const value = Number(form[field.key]);
      if (!Number.isFinite(value) || value < 0 || (field.rate && value > 1)) {
        setFormError(field.rate ? `${field.label} must be between 0 and 1.` : `${field.label} must be zero or greater.`); return;
      }
      values[field.key] = value;
    }
    if (Object.keys(values).length === 0) { setFormError('Enter at least one evaluation metric.'); return; }
    const request: CreateAiModelMetricRequest = {
      modelVersion: selectedModel.modelVersion, evaluationDatasetSize: datasetSize,
      ...values,
      ...(form.evaluationTimestamp ? { evaluationTimestamp: localDateTimeToInstant(form.evaluationTimestamp) } : {}),
    };
    setSaving(true); setFormError('');
    try {
      await aiAdminService.createMetric(selectedModel.id, request);
      setFormOpen(false); setForm(emptyMetricForm()); setPage(0);
      onNotice(`Evaluation metrics recorded for ${selectedModel.modelName} version ${selectedModel.modelVersion}.`);
      if (page === 0) await load();
    } catch (failure) { setFormError(apiErrorMessage(failure)); }
    finally { setSaving(false); }
  };

  if (!selectedModel) return <EmptyState title="Select a model first" body="Choose a model in AI Models to review or add its evaluation metrics."/>;
  return <section aria-label="Model metrics">
    <div className="mb-3 flex flex-wrap items-center justify-between gap-2"><div><h2 className="text-xl font-semibold">Metrics · {selectedModel.modelName}</h2><p className="text-sm text-navy/60">Version {selectedModel.modelVersion}</p></div><div className="flex gap-2"><button className="btn-s" onClick={onGoModels}>Change model</button><button disabled={pilot} className="btn-p" onClick={() => { setFormError(''); setForm(emptyMetricForm()); setFormOpen(true); }}>Add evaluation</button></div></div>
    <SectionError error={error} retry={() => void load()}/>
    {loading ? <LoadingSkeleton n={1}/> : !rows.length ? <EmptyState title="No evaluation metrics" body="No saved metrics exist for this model version yet."/> :
      <div className="card overflow-x-auto"><table className="w-full min-w-[850px] text-left text-sm"><thead><tr className="border-b border-navy/10">{['Evaluated', 'Version', 'Dataset', 'Accuracy', 'Precision', 'Recall', 'F1', 'MAE', 'RMSE'].map(label => <th className="p-2" key={label}>{label}</th>)}</tr></thead><tbody>{rows.map(row => <tr key={row.id} className="border-b border-navy/5"><td className="p-2">{showDate(row.evaluationTimestamp)}</td><td className="p-2">{row.modelVersion}</td><td className="p-2">{row.evaluationDatasetSize}</td><td className="p-2">{showValue(row.accuracy)}</td><td className="p-2">{showValue(row.precisionScore)}</td><td className="p-2">{showValue(row.recall)}</td><td className="p-2">{showValue(row.f1Score)}</td><td className="p-2">{showValue(row.meanAbsoluteError)}</td><td className="p-2">{showValue(row.rootMeanSquaredError)}</td></tr>)}</tbody></table></div>}
    <Pager page={page} pages={pages} loading={loading} onPage={setPage}/>
    <Modal open={formOpen} onClose={() => setFormOpen(false)} title="Add evaluation metrics">
      <form className="space-y-3" onSubmit={event => void submit(event)}>
        <p className="rounded-lg bg-navy/5 p-2 text-sm">Model version: <strong>{selectedModel.modelVersion}</strong>. Metrics will be saved against this registered version.</p>
        <label className="block text-sm">Evaluation dataset size<input className="inp mt-1" type="number" min="1" step="1" required value={form.evaluationDatasetSize} onChange={event => setForm({ ...form, evaluationDatasetSize: event.target.value })}/></label>
        <div className="grid gap-3 sm:grid-cols-2">{METRIC_FIELDS.map(field => <label key={field.key} className="block text-sm">{field.label}{field.rate && <span className="text-xs text-navy/50"> (0–1)</span>}<input className="inp mt-1" type="number" min="0" max={field.rate ? '1' : undefined} step="any" value={form[field.key]} onChange={event => setForm({ ...form, [field.key]: event.target.value })}/></label>)}</div>
        <label className="block text-sm">Evaluation timestamp <span className="text-xs text-navy/50">(optional)</span><input className="inp mt-1" type="datetime-local" value={form.evaluationTimestamp} onChange={event => setForm({ ...form, evaluationTimestamp: event.target.value })}/></label>
        {formError && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red">{formError}</p>}
        <div className="flex justify-end gap-2"><button type="button" className="btn-s" onClick={() => setFormOpen(false)}>Cancel</button><button className="btn-p" disabled={saving}>{saving ? 'Saving…' : 'Save metrics'}</button></div>
      </form>
    </Modal>
  </section>;
}

function PredictionSection({ models, onUseModel }: { models: AiModel[]; onUseModel: (model: AiModel) => void }) {
  const [rows, setRows] = useState<AiPredictionLog[]>([]);
  const [page, setPage] = useState(0);
  const [pages, setPages] = useState(0);
  const [type, setType] = useState<AiPredictionType | ''>('');
  const [modelId, setModelId] = useState('');
  const [modelIdInput, setModelIdInput] = useState('');
  const [from, setFrom] = useState('');
  const [to, setTo] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const load = async () => {
    if (from && to && from > to) { setError('The start date must not be after the end date.'); setRows([]); setLoading(false); return; }
    setLoading(true); setError('');
    try {
      const result = await aiAdminService.listPredictions({
        type: type || undefined, modelId: modelId.trim() || undefined,
        from: from ? `${from}T00:00:00Z` : undefined,
        to: to ? `${to}T23:59:59.999Z` : undefined,
        page, size: PAGE_SIZE,
      });
      setRows(result.content); setPages(result.totalPages);
    } catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setLoading(false); }
  };
  useEffect(() => { void load(); }, [page, type, modelId, from, to]);

  return <section aria-label="Prediction logs">
    <div className="mb-3"><h2 className="text-xl font-semibold">Saved prediction logs</h2><p className="text-sm text-navy/60">Read-only records returned by the backend. No prediction results are generated here.</p></div>
    <div className="mb-3 grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
      <select className="inp" aria-label="Filter prediction type" value={type} onChange={event => { setPage(0); setType(event.target.value as AiPredictionType | ''); }}><option value="">All prediction types</option>{PREDICTION_TYPES.map(value => <option key={value} value={value}>{humanize(value)}</option>)}</select>
      <input className="inp" aria-label="Filter prediction model ID" placeholder="Model UUID (optional)" value={modelIdInput} onChange={event => setModelIdInput(event.target.value)}/>
      <label className="text-xs text-navy/60">From<input type="date" className="inp mt-1" value={from} onChange={event => { setPage(0); setFrom(event.target.value); }}/></label>
      <label className="text-xs text-navy/60">Through<input type="date" className="inp mt-1" value={to} onChange={event => { setPage(0); setTo(event.target.value); }}/></label>
      <button className="btn-s self-end" onClick={() => { setPage(0); setModelId(modelIdInput.trim()); }}>Apply filters</button>
    </div>
    <div className="mb-3 flex flex-wrap gap-2"><button className="btn-s" disabled={loading} onClick={() => void load()}>Refresh logs</button>{models.map(model => <button key={model.id} className="btn-s py-1" onClick={() => { onUseModel(model); setPage(0); setModelIdInput(model.id); setModelId(model.id); }}>Use {model.modelName}</button>)}</div>
    <SectionError error={error} retry={() => void load()}/>
    {loading ? <LoadingSkeleton n={2}/> : !rows.length ? <EmptyState title="No saved prediction logs" body="No prediction records match these filters. This page does not create sample predictions."/> :
      <div className="space-y-3">{rows.map(row => <article className="card" key={row.id}>
        <div className="flex flex-wrap items-start justify-between gap-2"><div><h3 className="font-medium">{humanize(row.predictionType)}</h3><p className="text-xs text-navy/55">Model {row.modelId} · version {row.modelVersion}</p></div><span className="text-sm text-navy/60">{showDate(row.predictionTimestamp)}</span></div>
        <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-2 lg:grid-cols-4"><Detail label="Result" value={'outcome' in row.predictionResult ? row.predictionResult.outcome : `${row.predictionResult.forecastUnits} units / ${row.predictionResult.horizonDays} days`}/>{'acceptanceProbability' in row.predictionResult && <Detail label="Acceptance probability" value={`${(row.predictionResult.acceptanceProbability * 100).toFixed(1)}%`}/>}<Detail label="Confidence" value={row.confidence === null ? '—' : `${(row.confidence * 100).toFixed(1)}%`}/></dl>
      </article>)}</div>}
    <Pager page={page} pages={pages} loading={loading} onPage={setPage}/>
  </section>;
}

function TrainingSection({ selectedModel, onGoModels, onNotice }: { selectedModel: AiModel | null; onGoModels: () => void; onNotice: (value: string) => void }) {
  const [rows, setRows] = useState<AiTrainingRun[]>([]);
  const [page, setPage] = useState(0);
  const [pages, setPages] = useState(0);
  const [status, setStatus] = useState<AiTrainingStatus | ''>('');
  const [modelId, setModelId] = useState('');
  const [modelIdInput, setModelIdInput] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);
  const [selectedRun, setSelectedRun] = useState<AiTrainingRun | null>(null);
  const [runDetailsOpen, setRunDetailsOpen] = useState(false);
  const [updatingRun, setUpdatingRun] = useState<AiTrainingRun | null>(null);
  const [statusForm, setStatusForm] = useState<AiTrainingCompletionStatus>('SUCCEEDED');
  const [datasetSize, setDatasetSize] = useState('');
  const [errorInformation, setErrorInformation] = useState('');
  const [summaryValues, setSummaryValues] = useState<Record<string, string>>({});
  const [formError, setFormError] = useState('');

  const load = async () => {
    setLoading(true); setError('');
    try {
      const result = await aiAdminService.listTrainingRuns({ status: status || undefined, modelId: modelId.trim() || undefined, page, size: PAGE_SIZE });
      setRows(result.content); setPages(result.totalPages);
    } catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setLoading(false); }
  };
  useEffect(() => { void load(); }, [page, status, modelId]);

  const createMetadataRecord = async () => {
    if (!selectedModel) return;
    setSaving(true); setError('');
    try {
      await aiAdminService.createTrainingRun({ modelId: selectedModel.id, modelVersion: selectedModel.modelVersion });
      onNotice(`Training-run metadata record created for ${selectedModel.modelName}. No training job was started.`);
      setModelId(selectedModel.id); setModelIdInput(selectedModel.id); setStatus('TRAINING'); setPage(0);
      const refreshed = await aiAdminService.listTrainingRuns({ status: 'TRAINING', modelId: selectedModel.id, page: 0, size: PAGE_SIZE });
      setRows(refreshed.content); setPages(refreshed.totalPages);
    } catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setSaving(false); }
  };

  const showRun = async (run: AiTrainingRun) => {
    setError('');
    try {
      const detail = await aiAdminService.getTrainingRun(run.id);
      setSelectedRun(detail); setRunDetailsOpen(true);
    } catch (failure) { setError(apiErrorMessage(failure)); }
  };

  const openStatusUpdate = (run: AiTrainingRun) => {
    setUpdatingRun(run); setStatusForm('SUCCEEDED'); setDatasetSize(run.datasetSize ? String(run.datasetSize) : '');
    setErrorInformation(''); setSummaryValues({}); setFormError('');
  };

  const submitStatusUpdate = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault();
    if (!updatingRun) return;
    const count = datasetSize === '' ? undefined : Number(datasetSize);
    if (count !== undefined && (!Number.isInteger(count) || count < 0)) { setFormError('Dataset size must be a non-negative whole number.'); return; }
    if (statusForm === 'SUCCEEDED' && (!count || count <= 0)) { setFormError('A successful run requires a positive dataset size.'); return; }
    if (statusForm === 'FAILED' && !errorInformation.trim()) { setFormError('A failed run requires error information.'); return; }
    const evaluationSummary: AiTrainingEvaluationSummary = {};
    for (const field of SUMMARY_FIELDS) {
      const raw = summaryValues[field.key] ?? '';
      if (raw === '') continue;
      const value = Number(raw);
      const rate = ['accuracy', 'precision', 'recall', 'f1Score'].includes(field.key);
      if (!Number.isFinite(value) || value < 0 || (rate && value > 1)) {
        setFormError(rate ? `${field.label} must be between 0 and 1.` : `${field.label} must be zero or greater.`); return;
      }
      evaluationSummary[field.key] = value;
    }
    const request: CompleteAiTrainingRunRequest = {
      status: statusForm,
      ...(count !== undefined ? { datasetSize: count } : {}),
      ...(Object.keys(evaluationSummary).length ? { evaluationSummary } : {}),
      ...(errorInformation.trim() ? { errorInformation: errorInformation.trim() } : {}),
    };
    setSaving(true); setFormError('');
    try {
      await aiAdminService.completeTrainingRun(updatingRun.id, request);
      onNotice(`Training-run metadata updated to ${humanize(statusForm)}. No training job was started.`);
      setUpdatingRun(null);
      await load();
    } catch (failure) { setFormError(apiErrorMessage(failure)); }
    finally { setSaving(false); }
  };

  return <section aria-label="Training runs">
    <div className="mb-3 flex flex-wrap items-center justify-between gap-2"><div><h2 className="text-xl font-semibold">Training-run records</h2><p className="text-sm text-navy/60">These endpoints record metadata and statuses; they do not start model training.</p></div>
      {selectedModel ? <button className="btn-p" disabled={pilot || saving} onClick={() => void createMetadataRecord()}>{saving ? 'Creating…' : 'Create run record'}</button> : <button className="btn-s" onClick={onGoModels}>Select a model</button>}</div>
    {selectedModel && <p className="mb-3 rounded-lg bg-amber-50 p-3 text-sm text-amber-900">Selected: {selectedModel.modelName} · version {selectedModel.modelVersion}. Creating a record creates a <code>TRAINING</code> metadata entry only; it runs no Python or training process.</p>}
    <div className="mb-3 grid gap-2 sm:grid-cols-[1fr_1fr_auto]"><select className="inp" aria-label="Filter training runs by status" value={status} onChange={event => { setPage(0); setStatus(event.target.value as AiTrainingStatus | ''); }}><option value="">All run statuses</option>{TRAINING_STATUSES.map(value => <option value={value} key={value}>{humanize(value)}</option>)}</select><input className="inp" aria-label="Filter training runs by model ID" placeholder="Model UUID (optional)" value={modelIdInput} onChange={event => setModelIdInput(event.target.value)}/><button className="btn-s" onClick={() => { setPage(0); setModelId(modelIdInput.trim()); }}>Apply filters</button></div>
    <SectionError error={error} retry={() => void load()}/>
    {loading ? <LoadingSkeleton n={2}/> : !rows.length ? <EmptyState title="No training-run records" body="No saved run records match these filters."/> :
      <div className="space-y-3">{rows.map(run => <article className="card" key={run.id}>
        <div className="flex flex-wrap items-start justify-between gap-3"><div><div className="flex flex-wrap items-center gap-2"><h3 className="font-medium">{run.modelVersion}</h3><StatusBadge s={humanize(run.trainingStatus)}/></div><p className="mt-1 text-xs text-navy/55">Run {run.id} · Model {run.modelId}</p></div><div className="flex gap-2"><button className="btn-s" onClick={() => void showRun(run)}>Details</button>{!pilot && run.trainingStatus === 'TRAINING' && <button className="btn-s" onClick={() => openStatusUpdate(run)}>Update status</button>}</div></div>
        <dl className="mt-3 grid gap-2 text-sm sm:grid-cols-3"><Detail label="Dataset size" value={String(run.datasetSize)}/><Detail label="Started" value={showDate(run.trainingStartTime)}/><Detail label="Completed" value={showDate(run.trainingCompletionTime)}/></dl>
        {run.evaluationSummary && <p className="mt-3 text-sm">Evaluation summary: {Object.entries(run.evaluationSummary).map(([key, value]) => `${humanize(key)} ${value}`).join(' · ')}</p>}
      </article>)}</div>}
    <Pager page={page} pages={pages} loading={loading} onPage={setPage}/>

    <Modal open={runDetailsOpen} onClose={() => setRunDetailsOpen(false)} title="Training-run details">
      {selectedRun && <div className="space-y-3 text-sm"><Detail label="Run ID" value={selectedRun.id}/><Detail label="Model ID and version" value={`${selectedRun.modelId} · ${selectedRun.modelVersion}`}/><Detail label="Status" value={humanize(selectedRun.trainingStatus)}/><Detail label="Dataset size" value={String(selectedRun.datasetSize)}/><Detail label="Started" value={showDate(selectedRun.trainingStartTime)}/><Detail label="Completed" value={showDate(selectedRun.trainingCompletionTime)}/><Detail label="Evaluation summary" value={selectedRun.evaluationSummary ? Object.entries(selectedRun.evaluationSummary).map(([key, value]) => `${humanize(key)}: ${value}`).join(', ') : '—'}/><Detail label="Error information" value={selectedRun.errorInformation || '—'}/><p className="rounded-lg bg-amber-50 p-2 text-amber-900">This record reports metadata only. No training job is executed by this interface.</p></div>}
    </Modal>
    <Modal open={!!updatingRun} onClose={() => setUpdatingRun(null)} title="Update run record">
      {updatingRun && <form className="space-y-3" onSubmit={event => void submitStatusUpdate(event)}>
        <p className="rounded-lg bg-amber-50 p-2 text-sm text-amber-900">This changes saved run metadata only; it does not start or stop a training process.</p>
        <label className="block text-sm">Terminal status<select className="inp mt-1" value={statusForm} onChange={event => setStatusForm(event.target.value as AiTrainingCompletionStatus)}>{TERMINAL_STATUSES.map(value => <option value={value} key={value}>{humanize(value)}</option>)}</select></label>
        <label className="block text-sm">Dataset size<input className="inp mt-1" type="number" min="0" step="1" value={datasetSize} onChange={event => setDatasetSize(event.target.value)}/></label>
        <label className="block text-sm">Error information{statusForm === 'FAILED' && <span className="text-red"> (required)</span>}<textarea className="inp mt-1 min-h-16" maxLength={2000} value={errorInformation} onChange={event => setErrorInformation(event.target.value)}/></label>
        <fieldset><legend className="mb-2 text-sm font-medium">Evaluation summary (optional)</legend><div className="grid gap-2 sm:grid-cols-2">{SUMMARY_FIELDS.map(field => <label className="text-xs" key={field.key}>{field.label}<input className="inp mt-1" type="number" min="0" max={['accuracy', 'precision', 'recall', 'f1Score'].includes(field.key) ? '1' : undefined} step="any" value={summaryValues[field.key] ?? ''} onChange={event => setSummaryValues({ ...summaryValues, [field.key]: event.target.value })}/></label>)}</div></fieldset>
        {formError && <p role="alert" className="rounded-lg bg-red-50 p-3 text-sm text-red">{formError}</p>}
        <div className="flex justify-end gap-2"><button type="button" className="btn-s" onClick={() => setUpdatingRun(null)}>Cancel</button><button className="btn-p" disabled={saving}>{saving ? 'Saving…' : 'Save status'}</button></div>
      </form>}
    </Modal>
  </section>;
}
