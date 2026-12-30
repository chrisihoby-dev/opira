import {parseServerMoment} from './server-date.utils';

/** A `Date` as strict as Safari's: it reads the ISO format and nothing else. Node's own is as lenient as Chrome's. */
class StrictDate extends Date {
  constructor(value: string) {
    super(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d+)?)?Z$/.test(value) ? value : Number.NaN);
  }
}

describe('parseServerMoment, in a browser that reads only ISO dates', () => {
  beforeEach(() => vi.stubGlobal('Date', StrictDate));
  afterEach(() => vi.unstubAllGlobals());

  it('should read the moment as the scraper writes it', () => {
    expect(parseServerMoment('2026-12-30 16:18:35 UTC').toISOString()).toBe('2026-12-30T16:18:35.000Z');
  });

  it('should read it without its seconds, which the scraper leaves out when they are zero', () => {
    expect(parseServerMoment('2026-12-30 16:18 UTC').toISOString()).toBe('2026-12-30T16:18:00.000Z');
  });

  it('should still read an ISO moment', () => {
    expect(parseServerMoment('2026-12-30T16:18:35Z').toISOString()).toBe('2026-12-30T16:18:35.000Z');
  });
});
