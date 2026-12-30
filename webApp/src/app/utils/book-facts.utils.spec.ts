import {BookFacts, factsLine, subjectKey, validIsbn} from './book-facts.utils';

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

// The mobile app's BookFactsTest.kt holds the same cases.
describe('the ISBN shown on a book page', () => {
  it('is written without hyphens, spaces or label', () => {
    expect(validIsbn('9780306406157')).toBe('9780306406157');
    expect(validIsbn('978-3-16-148410-0')).toBe('9783161484100');
    expect(validIsbn('ISBN 0 306 40615 2')).toBe('0306406152');
    expect(validIsbn('316148410x')).toBe('316148410X');
  });

  it('is absent when the number is not an ISBN', () => {
    for (const number of ['1342', '9780306406158', '0306406153', '9770306406157', '  ', null, undefined]) {
      expect(validIsbn(number)).toBeNull();
    }
  });
});

describe('the value the search filters on for a subject', () => {
  it('is its heading in lower case, without the subdivision', () => {
    expect(subjectKey(' Science Fiction ')).toBe('science fiction');
    expect(subjectKey('Dinosaurs -- Juvenile literature')).toBe('dinosaurs');
  });
});
