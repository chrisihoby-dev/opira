import {BookFacts, factsLine} from './book-facts.utils';

// The mobile app's BookFactsTest.kt holds the same cases.
describe('the facts line of a book card', () => {
  const book: BookFacts = {publishedDate: '1865-11-26', pageCount: 96, language: 'en'};

  it('gives the year, the length and the language, in this order', () => {
    expect(factsLine(book)).toBe('1865 · 96 pages · English');
  });

  it('leaves out what is not known, with no dash and no lonely separator', () => {
    expect(factsLine({...book, publishedDate: null})).toBe('96 pages · English');
    expect(factsLine({...book, pageCount: null})).toBe('1865 · English');
    expect(factsLine({...book, language: null})).toBe('1865 · 96 pages');
    expect(factsLine({})).toBe('');
  });

  it('counts a defect of the source as not known', () => {
    expect(factsLine({publishedDate: '1111', pageCount: 0, language: ''})).toBe('');
    expect(factsLine({publishedDate: 'n.d.', pageCount: -4})).toBe('');
  });

  it('finds the year when the date is written the other way round', () => {
    expect(factsLine({...book, publishedDate: 'May 1, 2004'})).toBe('2004 · 96 pages · English');
  });

  it('writes one page in the singular', () => {
    expect(factsLine({...book, pageCount: 1})).toBe('1865 · 1 page · English');
  });
});
