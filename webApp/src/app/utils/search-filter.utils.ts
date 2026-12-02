import {BookFacetsDto, BookSearchQuery, FacetBucketDto} from '../services/dtos/book-search/book-search.dto';
import {ParamSource} from './erroneous-filter.utils';

/** The bounds the server enforces on `GET /search/books`; a value outside them is answered with 400. */
export const MAX_PAGE = 100_000;
export const MAX_PAGE_SIZE = 100;
export const MAX_TEXT_LENGTH = 200;
export const MAX_VALUES_PER_FILTER = 10;
export const MIN_YEAR = 1;
export const MAX_YEAR = 9999;
export const DEFAULT_PAGE_SIZE = 10;
const KNOWN_SOURCES: ReadonlySet<string> = new Set(['SCRAP', 'API']);
const YEARS_IN_A_DECADE = 10;

/** What the search page shows, all of it kept in the address so a refresh, the back button and a shared link keep it. */
export interface SearchFilterState {
  searchTerm: string;
  source: string;
  page: number;
  pageSize: number;
  languages: string[];
  categories: string[];
  authors: string[];
  yearFrom: number | null;
  yearTo: number | null;
}

export const EMPTY_SEARCH_FILTER: SearchFilterState = {
  searchTerm: '',
  source: '',
  page: 0,
  pageSize: DEFAULT_PAGE_SIZE,
  languages: [],
  categories: [],
  authors: [],
  yearFrom: null,
  yearTo: null,
};

/** The four groups of the filter panel. */
export type FacetGroupId = 'languages' | 'decades' | 'categories' | 'authors';

/** The part of the filter a group controls. */
type FilterListKey = 'languages' | 'categories' | 'authors';

/** Trimmed, not empty, not too long, no duplicate, and no more than the server accepts. */
function values(raw: string[]): string[] {
  const clean = raw.map((v) => v.trim()).filter((v) => v.length > 0 && v.length <= MAX_TEXT_LENGTH);
  return [...new Set(clean)].slice(0, MAX_VALUES_PER_FILTER);
}

function year(raw: string | null): number | null {
  if (raw === null || raw.trim() === '') return null;
  const n = Number(raw);
  return Number.isInteger(n) && n >= MIN_YEAR && n <= MAX_YEAR ? n : null;
}

function boundedInteger(raw: string | null, min: number, max: number, fallback: number): number {
  const n = Number(raw);
  return raw !== null && raw.trim() !== '' && Number.isInteger(n) && n >= min && n <= max ? n : fallback;
}

/**
 * Reads the filter from address parameters. Anything unknown or out of the server's bounds falls back to the default,
 * so the page never sends a request the server would refuse, even from an address typed by hand.
 */
export function parseSearchFilter(params: ParamSource): SearchFilterState {
  const source = (params.get('source') ?? '').toUpperCase();
  const from = year(params.get('yearFrom'));
  const to = year(params.get('yearTo'));
  const reversed = from !== null && to !== null && from > to;
  return {
    searchTerm: (params.get('q') ?? '').slice(0, MAX_TEXT_LENGTH),
    source: KNOWN_SOURCES.has(source) ? source : '',
    page: boundedInteger(params.get('page'), 0, MAX_PAGE, 0),
    pageSize: boundedInteger(params.get('pageSize'), 1, MAX_PAGE_SIZE, DEFAULT_PAGE_SIZE),
    languages: values(params.getAll('language')),
    categories: values(params.getAll('category')),
    authors: values(params.getAll('author')),
    yearFrom: reversed ? to : from,
    yearTo: reversed ? from : to,
  };
}

/** The address parameters of a filter; what is at its default is left out, so the plain search has a plain address. */
export function toSearchQueryParams(state: SearchFilterState): Record<string, string | string[]> {
  const params: Record<string, string | string[]> = {};
  if (state.searchTerm) params['q'] = state.searchTerm;
  if (state.source) params['source'] = state.source;
  if (state.page > 0) params['page'] = String(state.page);
  if (state.pageSize !== DEFAULT_PAGE_SIZE) params['pageSize'] = String(state.pageSize);
  if (state.languages.length) params['language'] = state.languages;
  if (state.categories.length) params['category'] = state.categories;
  if (state.authors.length) params['author'] = state.authors;
  if (state.yearFrom !== null) params['yearFrom'] = String(state.yearFrom);
  if (state.yearTo !== null) params['yearTo'] = String(state.yearTo);
  return params;
}

/** The request for this filter, with the facet counts. The source is only sent when the reader may filter on it. */
export function toSearchQuery(state: SearchFilterState, mayFilterSource: boolean): BookSearchQuery {
  return {
    searchTerm: state.searchTerm,
    page: state.page,
    pageSize: state.pageSize,
    source: mayFilterSource ? state.source : '',
    languages: state.languages,
    categories: state.categories,
    authors: state.authors,
    yearFrom: state.yearFrom,
    yearTo: state.yearTo,
    facets: true,
  };
}

/** The filter with this value added, or removed when it is already there. */
export function toggleValue(state: SearchFilterState, group: FilterListKey, value: string): SearchFilterState {
  const current = state[group];
  const next = current.includes(value) ? current.filter((v) => v !== value) : [...current, value];
  return {...state, page: 0, [group]: next.slice(0, MAX_VALUES_PER_FILTER)};
}

/** The decade as the facet names it (its first year) chosen by the range, or `null` when the range is not one decade. */
export function selectedDecade(state: SearchFilterState): string | null {
  const {yearFrom, yearTo} = state;
  const isDecade = yearFrom !== null && yearTo === yearFrom + YEARS_IN_A_DECADE - 1 && yearFrom % YEARS_IN_A_DECADE === 0;
  return isDecade ? String(yearFrom) : null;
}

/** The filter with this decade chosen, or with the years cleared when it is the one already chosen. */
export function toggleDecade(state: SearchFilterState, decade: string): SearchFilterState {
  if (selectedDecade(state) === decade) return {...state, page: 0, yearFrom: null, yearTo: null};
  const first = Number(decade);
  return {...state, page: 0, yearFrom: first, yearTo: Math.min(first + YEARS_IN_A_DECADE - 1, MAX_YEAR)};
}

/** The language as a reader names it (`en` becomes English); the code itself when the browser knows no name. */
export function languageLabel(code: string, locale = 'en'): string {
  try {
    const name = new Intl.DisplayNames([locale], {type: 'language', fallback: 'none'}).of(code);
    return name ?? code;
  } catch {
    // a code that is not a language tag (`und`, `English`) has no name
    return code;
  }
}

/** One line of a group of the panel. */
export interface FacetOption {
  value: string;
  label: string;
  /** `null` when the server did not count it (a chosen value that fell out of the top of its group). */
  count: number | null;
  selected: boolean;
}

/**
 * The lines of one group, in the order of the server, with the chosen ones marked. A chosen value the server no longer
 * lists is put first: each facet ignores its own filter and a value can fall out of the top, but it must stay visible so
 * it can be removed. A listed value keeps its place when it is chosen, so the line under the reader's cursor (or focus)
 * does not move.
 */
export function facetOptions(
  buckets: readonly FacetBucketDto[],
  selected: readonly string[],
  labelOf: (bucket: FacetBucketDto) => string = (b) => b.label,
  labelOfValue: (value: string) => string = (v) => v,
): FacetOption[] {
  const listed = new Set(buckets.map((b) => b.value));
  const unlisted: FacetOption[] = selected
    .filter((value) => !listed.has(value))
    .map((value) => ({value, label: labelOfValue(value), count: null, selected: true}));
  const options: FacetOption[] = buckets.map((b) => ({
    value: b.value,
    label: labelOf(b),
    count: b.count,
    selected: selected.includes(b.value),
  }));
  return [...unlisted, ...options];
}

/** The lines of the decade group: a decade is chosen by the range, and there is at most one. */
export function decadeOptions(buckets: readonly FacetBucketDto[], state: SearchFilterState): FacetOption[] {
  const decade = selectedDecade(state);
  return facetOptions(buckets, decade ? [decade] : [], (b) => b.label, (v) => `${v}s`);
}

/** One active filter shown as a removable chip. */
export interface SearchChip {
  id: string;
  label: string;
  remove: (state: SearchFilterState) => SearchFilterState;
}

function withoutValue(group: FilterListKey, value: string) {
  return (s: SearchFilterState): SearchFilterState => ({
    ...s,
    page: 0,
    [group]: s[group].filter((v) => v !== value),
  });
}

/** The active filters as chips: the chosen values, and a year range that is not one decade. The search and the page are not. */
export function searchChips(state: SearchFilterState, facets: BookFacetsDto | null): SearchChip[] {
  const chips: SearchChip[] = [];
  const labelFor = (buckets: readonly FacetBucketDto[] | undefined, value: string, fallback: string) =>
    buckets?.find((b) => b.value === value)?.label ?? fallback;
  for (const code of state.languages) {
    chips.push({id: `language:${code}`, label: languageLabel(code), remove: withoutValue('languages', code)});
  }
  for (const value of state.categories) {
    chips.push({
      id: `category:${value}`,
      label: labelFor(facets?.categories, value, value),
      remove: withoutValue('categories', value),
    });
  }
  for (const author of state.authors) {
    chips.push({id: `author:${author}`, label: author, remove: withoutValue('authors', author)});
  }
  const years = yearsLabel(state);
  if (years) {
    chips.push({id: 'years', label: years, remove: (s) => ({...s, page: 0, yearFrom: null, yearTo: null})});
  }
  return chips;
}

function yearsLabel(state: SearchFilterState): string | null {
  const {yearFrom, yearTo} = state;
  if (yearFrom === null && yearTo === null) return null;
  const decade = selectedDecade(state);
  if (decade) return `${decade}s`;
  if (yearFrom !== null && yearTo !== null) return yearFrom === yearTo ? String(yearFrom) : `${yearFrom} to ${yearTo}`;
  return yearFrom !== null ? `From ${yearFrom}` : `Until ${yearTo}`;
}

/** Whether any filter narrows the search (the search text, the source and the page do not count). */
export function hasFilters(state: SearchFilterState): boolean {
  return (
    state.languages.length + state.categories.length + state.authors.length > 0 ||
    state.yearFrom !== null ||
    state.yearTo !== null
  );
}

/** The filter without any of the narrowing filters; the search text and the source stay. */
export function withoutFilters(state: SearchFilterState): SearchFilterState {
  return {...state, page: 0, languages: [], categories: [], authors: [], yearFrom: null, yearTo: null};
}
