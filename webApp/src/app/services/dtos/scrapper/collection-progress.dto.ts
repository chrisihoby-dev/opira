export type CollectionSessionStatus =
  | 'PENDING'
  | 'HARVESTING'
  | 'HARVESTED'
  | 'IN_PROGRESS'
  | 'PAUSED'
  | 'COMPLETED'
  | 'PARTIALLY_COMPLETED'
  | 'FAILED';

export interface CollectionSessionProgressPayload {
  status: CollectionSessionStatus;
  totalHarvested: number;
  totalScraped: number;
  totalSuccess: number;
  totalFailure: number;
  externalErrors: number;
  isHarvestingComplete: boolean;
  pauseReason?: string | null;
  harvestError?: string | null;
  build?: string | null;
  canPause?: boolean;
  canResume?: boolean;
}

