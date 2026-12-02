import {
  EMPTY_FILTER,
  ErroneousFilterState,
  FILTER_PRESETS,
  fieldLabel,
  filterFromUrl,
  matchesPreset,
  parseErroneousFilter,
  toBookQuery,
  toQueryParams,
} from './erroneous-filter.utils';

const params = (query: string) => new URLSearchParams(query);

describe('erroneous filter helpers', () => {
  describe('the quick filters', () => {
    const needsDescription = FILTER_PRESETS.find((p) => p.id === 'needs-description')!;
    const noCover = FILTER_PRESETS.find((p) => p.id === 'no-cover')!;

    it('are recognised from the fields, in any order, whatever the search, source and page', () => {
      const state = {
        ...EMPTY_FILTER,
        searchTerm: 'dune',
        source: 'API',
        page: 2,
        missing: ['description' as const],
        present: ['isbn' as const, 'title' as const, 'authors' as const],
      };

      expect(matchesPreset(state, needsDescription)).toBe(true);
    });

    it('are not recognised when a field is added or missing', () => {
      const extra = {...EMPTY_FILTER, missing: ['cover' as const, 'isbn' as const]};
      const fewer = {...EMPTY_FILTER, missing: ['description' as const], present: ['title' as const]};

      expect(matchesPreset(extra, noCover)).toBe(false);
      expect(matchesPreset(fewer, needsDescription)).toBe(false);
      expect(matchesPreset(EMPTY_FILTER, noCover)).toBe(false);
    });

    it('only ask for known fields, never both lacking and having one', () => {
      for (const preset of FILTER_PRESETS) {
        expect(preset.missing.filter((k) => preset.present.includes(k))).toEqual([]);
        expect(preset.missing.length + preset.present.length).toBeGreaterThan(0);
        [...preset.missing, ...preset.present].forEach((k) => expect(fieldLabel(k)).not.toBe(k));
      }
    });
  });

  describe('reading the address', () => {
    it('gives the plain list for an address without parameters', () => {
      expect(parseErroneousFilter(params(''))).toEqual(EMPTY_FILTER);
    });

    it('reads every part of the filter', () => {
      const state = parseErroneousFilter(
        params('q=kotlin&source=api&page=3&size=20&missing=description&missing=cover&present=isbn'),
      );

      expect(state).toEqual({
        searchTerm: 'kotlin',
        source: 'API',
        page: 3,
        pageSize: 20,
        missing: ['description', 'cover'],
        present: ['isbn'],
      });
    });

    it('ignores what it does not know instead of failing', () => {
      const state = parseErroneousFilter(
        params('source=elsewhere&page=-2&size=7&missing=price&missing=Description&missing=description&present='),
      );

      expect(state.source).toBe('');
      expect(state.page).toBe(0);
      expect(state.pageSize).toBe(10);
      expect(state.missing).toEqual(['description']);
      expect(state.present).toEqual([]);
    });

    it('reads the filter of an address that has a path, and falls back for anything else', () => {
      expect(filterFromUrl('/erroneous-books?missing=isbn&source=SCRAP').missing).toEqual(['isbn']);
      expect(filterFromUrl('/erroneous-books')).toEqual(EMPTY_FILTER);
      expect(filterFromUrl(undefined)).toEqual(EMPTY_FILTER);
    });
  });

  describe('writing the address', () => {
    it('leaves out what is at its default, so the plain list has a plain address', () => {
      expect(toQueryParams(EMPTY_FILTER)).toEqual({});
    });

    it('keeps what was chosen, and reading it back gives the same filter', () => {
      const state: ErroneousFilterState = {
        searchTerm: 'kotlin',
        source: 'API',
        page: 2,
        pageSize: 50,
        missing: ['description', 'cover'],
        present: ['isbn'],
      };
      const written = toQueryParams(state);
      const address = new URLSearchParams();
      for (const [name, value] of Object.entries(written)) {
        for (const v of Array.isArray(value) ? value : [value]) address.append(name, v);
      }

      expect(parseErroneousFilter(address)).toEqual(state);
    });
  });

  it('turns a filter into the query of the list API', () => {
    expect(toBookQuery({...EMPTY_FILTER, missing: ['title'], source: 'SCRAP', page: 1})).toEqual({
      searchTerm: '',
      page: 1,
      pageSize: 10,
      source: 'SCRAP',
      missing: ['title'],
      present: [],
    });
  });

  it('labels a field for the admin, and keeps an unknown key as it is', () => {
    expect(fieldLabel('isbn')).toBe('ISBN');
    expect(fieldLabel('whatever')).toBe('whatever');
  });
});
