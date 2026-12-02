import {ErroneousBookQuery, MissingFieldKey} from '../services/dtos/book-search/book-search.dto';

/** The mandatory fields, in the order of the form, with the label shown to the admin. */
export const MISSING_FIELDS: readonly {key: MissingFieldKey; label: string}[] = [
  {key: 'title', label: 'Title'},
  {key: 'authors', label: 'Authors'},
  {key: 'isbn', label: 'ISBN'},
  {key: 'cover', label: 'Cover'},
  {key: 'description', label: 'Description'},
];

/** A one-click combination of the "lacks" and "has" filters, for the lists the admin works through most. */
export interface FilterPreset {
  id: string;
  label: string;
  /** What it explains, shown as a tooltip. */
  hint: string;
  missing: MissingFieldKey[];
  present: MissingFieldKey[];
}

export const FILTER_PRESETS: readonly FilterPreset[] = [
  {
    id: 'needs-description',
    label: 'Needs a description',
    hint: 'Only the description is missing: title, authors and ISBN are there.',
    missing: ['description'],
    present: ['title', 'authors', 'isbn'],
  },
  {id: 'no-cover', label: 'No cover', hint: 'The cover is missing.', missing: ['cover'], present: []},
  {id: 'no-isbn', label: 'No ISBN', hint: 'The ISBN is missing.', missing: ['isbn'], present: []},
];

/** The same fields, whatever the order. */
function sameFields(a: readonly string[], b: readonly string[]): boolean {
  return a.length === b.length && a.every((key) => b.includes(key));
}

/** Whether the filter asks for exactly the fields of a preset (the search, source and page do not matter). */
export function matchesPreset(state: ErroneousFilterState, preset: FilterPreset): boolean {
  return sameFields(state.missing, preset.missing) && sameFields(state.present, preset.present);
}

export const PAGE_SIZES =[5, 10, 20, 50] as const;
const DEFAULT_PAGE_SIZE = 10;
const KNOWN_KEYS: ReadonlySet<string> = new Set(MISSING_FIELDS.map((f) => f.key));
const KNOWN_SOURCES: ReadonlySet<string> = new Set(['SCRAP', 'API']);

/** What the screen shows, all of it kept in the address so a refresh, the back button and a shared link keep it. */
export interface ErroneousFilterState {
  searchTerm: string;
  source: string;
  page: number;
  pageSize: number;
  missing: MissingFieldKey[];
  present: MissingFieldKey[];
}

export const EMPTY_FILTER: ErroneousFilterState = {
  searchTerm: '',
  source: '',
  page: 0,
  pageSize: DEFAULT_PAGE_SIZE,
  missing: [],
  present: [],
};

/** A source of values by name, like Angular's `ParamMap` or `URLSearchParams`. */
export interface ParamSource {
  get(name: string): string | null;
  getAll(name: string): string[];
}

function fields(values: string[]): MissingFieldKey[] {
  const known = values.map((v) => v.trim().toLowerCase()).filter((v) => KNOWN_KEYS.has(v));
  return [...new Set(known)] as MissingFieldKey[];
}

/** Reads the filter from address parameters. Anything unknown or out of range falls back to the default. */
export function parseErroneousFilter(params: ParamSource): ErroneousFilterState {
  const page = Number(params.get('page'));
  const size = Number(params.get('size'));
  const source = (params.get('source') ?? '').toUpperCase();
  return {
    searchTerm: params.get('q') ?? '',
    source: KNOWN_SOURCES.has(source) ? source : '',
    page: Number.isInteger(page) && page > 0 ? page : 0,
    pageSize: (PAGE_SIZES as readonly number[]).includes(size) ? size : DEFAULT_PAGE_SIZE,
    missing: fields(params.getAll('missing')),
    present: fields(params.getAll('present')),
  };
}

/** The address parameters of a filter; what is at its default is left out, so the plain list has a plain address. */
export function toQueryParams(state: ErroneousFilterState): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {};
  if (state.searchTerm) params['q'] = state.searchTerm;
  if (state.source) params['source'] = state.source;
  if (state.page > 0) params['page'] = String(state.page);
  if (state.pageSize !== DEFAULT_PAGE_SIZE) params['size'] = String(state.pageSize);
  if (state.missing.length) params['missing'] = state.missing;
  if (state.present.length) params['present'] = state.present;
  return params;
}

/** The query of the list API for this filter. */
export function toBookQuery(state: ErroneousFilterState): ErroneousBookQuery {
  return {
    searchTerm: state.searchTerm,
    page: state.page,
    pageSize: state.pageSize,
    source: state.source,
    missing: state.missing,
    present: state.present,
  };
}

/** The filter of an address such as `/erroneous-books?missing=description&source=API`; the plain list for any other. */
export function filterFromUrl(url: string | undefined | null): ErroneousFilterState {
  if (!url) return EMPTY_FILTER;
  const queryStart = url.indexOf('?');
  return parseErroneousFilter(new URLSearchParams(queryStart >= 0 ? url.slice(queryStart + 1) : ''));
}

/** The label of a field key, for chips and buttons. */
export function fieldLabel(key: string): string {
  return MISSING_FIELDS.find((f) => f.key === key)?.label ?? key;
}
