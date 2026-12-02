import {AiFixFieldOrigin, AiFixReview} from '../services/dtos/book-errors/book-errors.dto';

/** Human-readable names for the mandatory fields the server may report as still missing. */
const FIELD_LABELS: Record<string, string> = {
  title: 'title',
  cover: 'cover',
  description: 'description',
  isbn: 'ISBN',
  authors: 'authors',
};

/** Where one proposed value comes from, as the reviewer should see it. */
export interface FieldProvenance {
  origin: AiFixFieldOrigin;
  label: string;
}

/**
 * Provenance of the proposed value of `field`, or null when the proposal left that field unchanged.
 * A value written by a language model always asks for a check; one copied from a catalog names its source.
 */
export function fieldProvenance(review: AiFixReview | null | undefined, field: string): FieldProvenance | null {
  const origin = review?.fieldOrigins?.[field];
  if (!origin) return null;
  if (origin === 'AI') return {origin, label: 'AI-generated: review before saving'};
  const source = review?.fieldSources?.[field];
  return {origin, label: source ? `From ${source}` : 'From a catalog record'};
}

/** Origins and sources to send with a save: the ones the admin left as proposed. */
export interface SavedProvenance {
  fieldOrigins: Record<string, AiFixFieldOrigin>;
  fieldSources: Record<string, string>;
}

/** Compares two form values the way a person would: trimmed text, and an empty value equal to a missing one. */
const normalized = (value: unknown): unknown => {
  if (Array.isArray(value)) return value.map((item) => String(item).trim());
  if (typeof value === 'string') return value.trim();
  return value ?? '';
};

const sameValue = (a: unknown, b: unknown): boolean => JSON.stringify(normalized(a)) === JSON.stringify(normalized(b));

/**
 * The origin of every proposed value that is still what is being saved. A field the admin changed (or replaced, like a
 * cover they uploaded) is left out: what they wrote is theirs, so it must not stay marked as AI or as a catalog value.
 */
export function provenanceToSave(
  review: AiFixReview | null | undefined,
  proposed: Record<string, unknown>,
  saving: Record<string, unknown>,
): SavedProvenance {
  const fieldOrigins: Record<string, AiFixFieldOrigin> = {};
  const fieldSources: Record<string, string> = {};
  for (const [field, origin] of Object.entries(review?.fieldOrigins ?? {})) {
    if (!(field in proposed) || !sameValue(proposed[field], saving[field])) continue;
    fieldOrigins[field] = origin;
    const source = review?.fieldSources?.[field];
    if (source) fieldSources[field] = source;
  }
  return {fieldOrigins, fieldSources};
}

/** Notes to show above the form: rejected values and fields that are not proposed, each with its reason. */
export function reviewWarnings(review: AiFixReview | null | undefined): string[] {
  return (review?.warnings ?? []).filter((warning) => warning.trim().length > 0);
}

/** "title, cover" style text for the fields still missing, or '' when nothing is missing. */
export function stillMissingText(review: AiFixReview | null | undefined): string {
  return (review?.stillMissing ?? []).map((field) => FIELD_LABELS[field] ?? field).join(', ');
}
