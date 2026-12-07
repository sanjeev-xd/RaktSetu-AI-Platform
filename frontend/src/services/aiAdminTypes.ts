/** UUID values and Java Instant values are represented by their JSON string forms. */
export type UUID = string;
export type InstantString = string;

export type AiModelType = 'DONOR_RESPONSE' | 'BLOOD_DEMAND_FORECAST';
export type AiModelStatus = 'REGISTERED' | 'TRAINING' | 'ACTIVE' | 'INACTIVE' | 'FAILED';
export type AiPredictionType = 'DONOR_RESPONSE' | 'BLOOD_DEMAND_FORECAST';
export type AiTrainingStatus = 'TRAINING' | 'SUCCEEDED' | 'INSUFFICIENT_DATA' | 'FAILED' | 'CANCELLED';
export type AiTrainingCompletionStatus = Exclude<AiTrainingStatus, 'TRAINING'>;

export interface AiAdminPage<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface AiModel {
  id: UUID;
  modelName: string;
  modelType: AiModelType;
  description: string | null;
  modelVersion: string;
  framework: string;
  modelStatus: AiModelStatus;
  artifactLocation: string | null;
  createdAt: InstantString;
  updatedAt: InstantString;
  deploymentTimestamp: InstantString | null;
}

export interface RegisterAiModelRequest {
  modelName: string;
  modelType: AiModelType;
  description?: string | null;
  modelVersion: string;
  framework: string;
  artifactLocation?: string | null;
}

/** Version and model type are intentionally immutable through this backend DTO. */
export interface UpdateAiModelRequest {
  modelName: string;
  description?: string | null;
  framework: string;
  artifactLocation?: string | null;
}

export interface ListAiModelsQuery {
  type?: AiModelType;
  status?: AiModelStatus;
  page?: number;
  size?: number;
}

export interface AiModelMetric {
  id: UUID;
  aiModelId: UUID;
  modelVersion: string;
  accuracy: number | null;
  precisionScore: number | null;
  recall: number | null;
  f1Score: number | null;
  meanAbsoluteError: number | null;
  rootMeanSquaredError: number | null;
  evaluationDatasetSize: number;
  evaluationTimestamp: InstantString;
}

export interface CreateAiModelMetricRequest {
  modelVersion: string;
  accuracy?: number | null;
  precisionScore?: number | null;
  recall?: number | null;
  f1Score?: number | null;
  meanAbsoluteError?: number | null;
  rootMeanSquaredError?: number | null;
  evaluationDatasetSize: number;
  evaluationTimestamp?: InstantString | null;
}

export interface AiMetricListQuery {
  page?: number;
  size?: number;
}

export interface DonorResponsePredictionResult {
  outcome: 'ACCEPTED' | 'REJECTED';
  acceptanceProbability: number;
}

export interface BloodDemandPredictionResult {
  forecastUnits: number;
  horizonDays: number;
}

export type AiPredictionResult = DonorResponsePredictionResult | BloodDemandPredictionResult;

interface CreateAiPredictionRequestBase {
  modelId: UUID;
  modelVersion: string;
  confidence?: number | null;
  predictionTimestamp?: InstantString | null;
}

export type CreateAiPredictionRequest = CreateAiPredictionRequestBase & (
  | { predictionType: 'DONOR_RESPONSE'; predictionResult: DonorResponsePredictionResult }
  | { predictionType: 'BLOOD_DEMAND_FORECAST'; predictionResult: BloodDemandPredictionResult }
);

export interface AiPredictionLog {
  id: UUID;
  modelId: UUID;
  modelVersion: string;
  predictionType: AiPredictionType;
  inputReference: UUID;
  predictionResult: AiPredictionResult;
  confidence: number | null;
  predictionTimestamp: InstantString;
}

export interface ListAiPredictionsQuery {
  type?: AiPredictionType;
  modelId?: UUID;
  from?: InstantString;
  to?: InstantString;
  page?: number;
  size?: number;
}

export interface CreateAiTrainingRunRequest {
  modelId: UUID;
  modelVersion: string;
}

export interface AiTrainingEvaluationSummary {
  accuracy?: number;
  precision?: number;
  recall?: number;
  f1Score?: number;
  mae?: number;
  rmse?: number;
}

export interface CompleteAiTrainingRunRequest {
  status: AiTrainingCompletionStatus;
  datasetSize?: number;
  evaluationSummary?: AiTrainingEvaluationSummary | null;
  errorInformation?: string | null;
}

export interface AiTrainingRun {
  id: UUID;
  modelId: UUID;
  modelVersion: string;
  trainingStatus: AiTrainingStatus;
  datasetSize: number;
  trainingStartTime: InstantString;
  trainingCompletionTime: InstantString | null;
  evaluationSummary: AiTrainingEvaluationSummary | null;
  errorInformation: string | null;
}

export interface ListAiTrainingRunsQuery {
  status?: AiTrainingStatus;
  modelId?: UUID;
  page?: number;
  size?: number;
}
