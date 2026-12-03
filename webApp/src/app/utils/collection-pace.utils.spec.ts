import {maxConcurrencyFor, withinSourcePace} from './collection-pace.utils';

describe('collection pace', () => {
  it('names, for each source, the most requests at once the collection service runs', () => {
    expect(maxConcurrencyFor('BOOKS_TO_SCRAPE')).toBe(10);
    expect(maxConcurrencyFor('GUTENBERG')).toBe(3);
    expect(maxConcurrencyFor('GOOGLE_BOOKS')).toBe(2);
    expect(maxConcurrencyFor('CROSSREF')).toBe(1);
  });

  it('keeps the former limit of 10 for a source it does not know', () => {
    expect(maxConcurrencyFor('SOMETHING_NEW')).toBe(10);
    expect(maxConcurrencyFor(undefined)).toBe(10);
    expect(maxConcurrencyFor(null)).toBe(10);
  });

  it('brings a pace within the limits of its source, as the service will run it', () => {
    expect(withinSourcePace('GUTENBERG', 5)).toBe(3);
    expect(withinSourcePace('BOOKS_TO_SCRAPE', 5)).toBe(5);
    expect(withinSourcePace('BOOKS_TO_SCRAPE', 0)).toBe(1);
    expect(withinSourcePace('CROSSREF', 3)).toBe(1);
  });
});
