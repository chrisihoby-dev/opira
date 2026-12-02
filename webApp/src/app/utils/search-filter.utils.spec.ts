import {BookFacetsDto} from '../services/dtos/book-search/book-search.dto';
import {
  DEFAULT_PAGE_SIZE,
  EMPTY_SEARCH_FILTER,
  MAX_PAGE,
  MAX_PAGE_SIZE,
  MAX_TEXT_LENGTH,
  MAX_VALUES_PER_FILTER,
  SearchFilterState,
  decadeOptions,
  facetOptions,
  hasFilters,
  languageLabel,
  parseSearchFilter,
  searchChips,
  selectedDecade,
  toSearchQuery,
  toSearchQueryParams,
  toggleDecade,
  toggleValue,
  withoutFilters,
} from './search-filter.utils';

const params = (query: string) => new URLSearchParams(query);
const state = (patch: Partial<SearchFilterState> = {}): SearchFilterState => ({...EMPTY_SEARCH_FILTER, ...patch});

describe('search filter helpers', () => {
  describe('reading the address', () => {
    it('gives the plain search for an address without parameters', () => {
      expect(parseSearchFilter(params(''))).toEqual(EMPTY_SEARCH_FILTER);
    });

    it('reads every part of the filter', () => {
      const parsed = parseSearchFilter(
        params(
          'q=war&source=api&page=3&pageSize=20&language=en&language=fr&category=fiction&author=Stephen%20King&yearFrom=1990&yearTo=1999',
        ),
      );

      expect(parsed).toEqual({
        searchTerm: 'war',
        source: 'API',
        page: 3,
        pageSize: 20,
        languages: ['en', 'fr'],
        categories: ['fiction'],
        authors: ['Stephen King'],
        yearFrom: 1990,
        yearTo: 1999,
      });
    });

    it('falls back to the default for a number that is not a whole number in range', () => {
      for (const bad of ['-1', 'abc', '1.5', '', String(MAX_PAGE + 1)]) {
        expect(parseSearchFilter(params(`page=${bad}`)).page).toBe(0);
      }
      for (const bad of ['0', '-5', 'x', String(MAX_PAGE_SIZE + 1)]) {
        expect(parseSearchFilter(params(`pageSize=${bad}`)).pageSize).toBe(DEFAULT_PAGE_SIZE);
      }
      expect(parseSearchFilter(params(`page=${MAX_PAGE}&pageSize=${MAX_PAGE_SIZE}`))).toMatchObject({
        page: MAX_PAGE,
        pageSize: MAX_PAGE_SIZE,
      });
    });

    it('drops a year that is not in 1 to 9999, and puts a reversed range in order', () => {
      expect(parseSearchFilter(params('yearFrom=0&yearTo=10000'))).toMatchObject({yearFrom: null, yearTo: null});
      expect(parseSearchFilter(params('yearFrom=abc')).yearFrom).toBeNull();
      expect(parseSearchFilter(params('yearFrom=2000&yearTo=1990'))).toMatchObject({yearFrom: 1990, yearTo: 2000});
    });

    it('keeps the filter inside what the server accepts', () => {
      const many = Array.from({length: MAX_VALUES_PER_FILTER + 5}, (_, i) => `language=l${i}`).join('&');
      expect(parseSearchFilter(params(many)).languages).toHaveLength(MAX_VALUES_PER_FILTER);

      const long = 'x'.repeat(MAX_TEXT_LENGTH + 1);
      const parsed = parseSearchFilter(params(`q=${long}&author=${long}&category=ok`));
      expect(parsed.searchTerm).toHaveLength(MAX_TEXT_LENGTH);
      expect(parsed.authors).toEqual([]);
      expect(parsed.categories).toEqual(['ok']);
    });

    it('ignores blanks and repeated values, and an unknown source', () => {
      const parsed = parseSearchFilter(params('language=en&language=&language=%20&language=en&source=other'));

      expect(parsed.languages).toEqual(['en']);
      expect(parsed.source).toBe('');
    });
  });

  describe('writing the address', () => {
    it('leaves out what is at its default', () => {
      expect(toSearchQueryParams(EMPTY_SEARCH_FILTER)).toEqual({});
    });

    it('writes what is set, and reads back the same filter', () => {
      const filter = state({
        searchTerm: 'war',
        source: 'SCRAP',
        page: 2,
        pageSize: 50,
        languages: ['en'],
        categories: ['fiction', 'history'],
        authors: ['Ann Author'],
        yearFrom: 1990,
        yearTo: 1999,
      });
      const written = toSearchQueryParams(filter);
      const url = new URLSearchParams();
      Object.entries(written).forEach(([key, value]) =>
        (Array.isArray(value) ? value : [value]).forEach((v) => url.append(key, v)),
      );

      expect(written['language']).toEqual(['en']);
      expect(written['category']).toEqual(['fiction', 'history']);
      expect(written['pageSize']).toBe('50');
      expect(parseSearchFilter(url)).toEqual(filter);
    });
  });

  describe('the request', () => {
    it('asks for the facets and carries every filter', () => {
      const query = toSearchQuery(state({searchTerm: 'war', languages: ['en'], yearFrom: 1990, yearTo: 1999}), false);

      expect(query).toMatchObject({searchTerm: 'war', languages: ['en'], yearFrom: 1990, yearTo: 1999, facets: true});
    });

    it('sends the source only to a reader who may filter on it', () => {
      expect(toSearchQuery(state({source: 'API'}), true).source).toBe('API');
      expect(toSearchQuery(state({source: 'API'}), false).source).toBe('');
    });
  });

  describe('choosing values', () => {
    it('adds a value, removes it when it is chosen again, and goes back to the first page', () => {
      const added = toggleValue(state({page: 4}), 'languages', 'en');
      expect(added).toMatchObject({languages: ['en'], page: 0});

      const more = toggleValue(added, 'languages', 'fr');
      expect(more.languages).toEqual(['en', 'fr']);
      expect(toggleValue(more, 'languages', 'en').languages).toEqual(['fr']);
    });

    it('never goes past the number of values the server accepts', () => {
      let filter = state();
      for (let i = 0; i < MAX_VALUES_PER_FILTER + 3; i++) filter = toggleValue(filter, 'authors', `a${i}`);

      expect(filter.authors).toHaveLength(MAX_VALUES_PER_FILTER);
    });

    it('chooses a decade as a range, and clears it when it is chosen again', () => {
      const chosen = toggleDecade(state({page: 2}), '1990');
      expect(chosen).toMatchObject({yearFrom: 1990, yearTo: 1999, page: 0});
      expect(selectedDecade(chosen)).toBe('1990');

      expect(toggleDecade(chosen, '1990')).toMatchObject({yearFrom: null, yearTo: null});
      expect(toggleDecade(chosen, '2000')).toMatchObject({yearFrom: 2000, yearTo: 2009});
    });

    it('does not take a range that is not one whole decade for a decade', () => {
      expect(selectedDecade(state({yearFrom: 1985, yearTo: 1994}))).toBeNull();
      expect(selectedDecade(state({yearFrom: 1990, yearTo: 1995}))).toBeNull();
      expect(selectedDecade(state({yearFrom: 1990}))).toBeNull();
      expect(selectedDecade(EMPTY_SEARCH_FILTER)).toBeNull();
    });
  });

  describe('the lines of a group', () => {
    const buckets = [
      {value: 'en', count: 40, label: 'en'},
      {value: 'fr', count: 7, label: 'fr'},
      {value: 'de', count: 2, label: 'de'},
    ];

    it('keeps the order of the server and marks the chosen values, so a line does not move when it is chosen', () => {
      const options = facetOptions(buckets, ['de']);

      expect(options.map((o) => o.value)).toEqual(['en', 'fr', 'de']);
      expect(options.map((o) => o.selected)).toEqual([false, false, true]);
      expect(options[2].count).toBe(2);
    });

    it('puts a chosen value the server no longer lists first, without a count', () => {
      const options = facetOptions(buckets, ['ja'], (b) => b.label, (v) => `lang ${v}`);

      expect(options[0]).toEqual({value: 'ja', label: 'lang ja', count: null, selected: true});
      expect(options).toHaveLength(4);
    });

    it('shows the label the server gave', () => {
      const categories = [{value: 'science fiction', count: 3, label: 'Science Fiction'}];

      expect(facetOptions(categories, [])[0].label).toBe('Science Fiction');
    });

    it('marks the decade of the range as chosen', () => {
      const decades = [
        {value: '1980', count: 5, label: '1980s'},
        {value: '1990', count: 9, label: '1990s'},
      ];
      const options = decadeOptions(decades, state({yearFrom: 1990, yearTo: 1999}));

      expect(options.map((o) => [o.value, o.selected])).toEqual([
        ['1980', false],
        ['1990', true],
      ]);
      expect(decadeOptions(decades, state()).every((o) => !o.selected)).toBe(true);
    });
  });

  describe('the active filters', () => {
    const facets: BookFacetsDto = {
      languages: [],
      decades: [],
      categories: [{value: 'science fiction', count: 3, label: 'Science Fiction'}],
      authors: [],
    };

    it('are one chip for each chosen value, with the label of the facet', () => {
      const filter = state({
        languages: ['en'],
        categories: ['science fiction', 'unlisted'],
        authors: ['Ann Author'],
        yearFrom: 1990,
        yearTo: 1999,
      });

      expect(searchChips(filter, facets).map((c) => c.label)).toEqual([
        'English',
        'Science Fiction',
        'unlisted',
        'Ann Author',
        '1990s',
      ]);
    });

    it('describe a range that is not one decade by its years', () => {
      expect(searchChips(state({yearFrom: 1985, yearTo: 1992}), null)[0].label).toBe('1985 to 1992');
      expect(searchChips(state({yearFrom: 2001, yearTo: 2001}), null)[0].label).toBe('2001');
      expect(searchChips(state({yearFrom: 1950}), null)[0].label).toBe('From 1950');
      expect(searchChips(state({yearTo: 1950}), null)[0].label).toBe('Until 1950');
    });

    it('are none for the search text, the source and the page', () => {
      expect(searchChips(state({searchTerm: 'war', source: 'API', page: 3}), null)).toEqual([]);
    });

    it('remove only their own value, and go back to the first page', () => {
      const filter = state({languages: ['en', 'fr'], authors: ['Ann Author'], yearFrom: 1990, yearTo: 1999, page: 5});
      const chips = searchChips(filter, null);

      const withoutEnglish = chips.find((c) => c.id === 'language:en')!.remove(filter);
      expect(withoutEnglish).toMatchObject({languages: ['fr'], authors: ['Ann Author'], page: 0});

      const withoutYears = chips.find((c) => c.id === 'years')!.remove(filter);
      expect(withoutYears).toMatchObject({yearFrom: null, yearTo: null, languages: ['en', 'fr']});
    });

    it('can all be cleared at once, keeping the search and the source', () => {
      const filter = state({searchTerm: 'war', source: 'API', languages: ['en'], yearFrom: 1990, page: 2});

      expect(hasFilters(filter)).toBe(true);
      expect(withoutFilters(filter)).toEqual(state({searchTerm: 'war', source: 'API'}));
      expect(hasFilters(withoutFilters(filter))).toBe(false);
      expect(hasFilters(state({searchTerm: 'war', source: 'API', page: 3}))).toBe(false);
    });
  });

  describe('the name of a language', () => {
    it('is the name a reader knows when there is one', () => {
      expect(languageLabel('en')).toBe('English');
      expect(languageLabel('fr')).toBe('French');
    });

    it('is the code itself when there is no name', () => {
      // the API can return a spelling that is not a code (`English`); the names ICU gives to codes like `und` vary
      expect(languageLabel('English')).toBe('English');
      expect(languageLabel('not a code!')).toBe('not a code!');
    });
  });
});
