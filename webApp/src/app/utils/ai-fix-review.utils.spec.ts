import {fieldProvenance, provenanceToSave, reviewWarnings, stillMissingText} from './ai-fix-review.utils';
import {AiFixReview} from '../services/dtos/book-errors/book-errors.dto';

describe('ai-fix-review.utils', () => {
  const review: AiFixReview = {
    fieldOrigins: {description: 'AI', isbn: 'LOOKUP', cover: 'LOOKUP'},
    fieldSources: {isbn: 'Open Library (OL1W), edition published 2003'},
    stillMissing: ['cover', 'isbn'],
    warnings: ['Cover not found.', '  '],
  };

  describe('fieldProvenance', () => {
    it('should ask for a check on a value written by the AI', () => {
      expect(fieldProvenance(review, 'description')).toEqual({
        origin: 'AI',
        label: 'AI-generated: review before saving',
      });
    });

    it('should name the source of a value copied from a catalog', () => {
      expect(fieldProvenance(review, 'isbn')).toEqual({
        origin: 'LOOKUP',
        label: 'From Open Library (OL1W), edition published 2003',
      });
    });

    it('should still say "catalog" when the source text is missing', () => {
      expect(fieldProvenance(review, 'cover')).toEqual({origin: 'LOOKUP', label: 'From a catalog record'});
    });

    it('should return null for a field the proposal did not change', () => {
      expect(fieldProvenance(review, 'title')).toBeNull();
    });

    it('should return null for a response without provenance (older server) or without a review', () => {
      expect(fieldProvenance({}, 'description')).toBeNull();
      expect(fieldProvenance(null, 'description')).toBeNull();
      expect(fieldProvenance(undefined, 'description')).toBeNull();
    });
  });

  describe('reviewWarnings', () => {
    it('should drop blank warnings', () => {
      expect(reviewWarnings(review)).toEqual(['Cover not found.']);
    });

    it('should be empty when there are none', () => {
      expect(reviewWarnings({})).toEqual([]);
      expect(reviewWarnings(null)).toEqual([]);
    });
  });

  describe('stillMissingText', () => {
    it('should name the missing fields in readable form', () => {
      expect(stillMissingText(review)).toBe('cover, ISBN');
    });

    it('should keep an unknown field name as is and be empty when nothing is missing', () => {
      expect(stillMissingText({stillMissing: ['pageCount']})).toBe('pageCount');
      expect(stillMissingText({})).toBe('');
    });
  });

  describe('provenanceToSave', () => {
    const proposed = {
      title: 'A Title',
      description: 'Written by a model.',
      isbn: '9780306406157',
      authors: ['An Author'],
      cover: 'https://img/c.png',
    };
    const review2: AiFixReview = {
      fieldOrigins: {description: 'AI', isbn: 'LOOKUP', cover: 'LOOKUP'},
      fieldSources: {isbn: 'Open Library (OL1W)', cover: 'Opira catalog (b1)'},
    };

    it('should keep the origin and the source of every value saved as proposed', () => {
      expect(provenanceToSave(review2, proposed, proposed)).toEqual({
        fieldOrigins: {description: 'AI', isbn: 'LOOKUP', cover: 'LOOKUP'},
        fieldSources: {isbn: 'Open Library (OL1W)', cover: 'Opira catalog (b1)'},
      });
    });

    it('should drop the origin of a text the admin rewrote, so it is not labelled as AI-written', () => {
      const saved = provenanceToSave(review2, proposed, {...proposed, description: 'Rewritten by a person.'});
      expect(saved.fieldOrigins).toEqual({isbn: 'LOOKUP', cover: 'LOOKUP'});
    });

    it('should drop the origin of a cover the admin replaced', () => {
      const saved = provenanceToSave(review2, proposed, {...proposed, cover: 'https://uploaded/me.png'});
      expect(saved.fieldOrigins['cover']).toBeUndefined();
      expect(saved.fieldSources['cover']).toBeUndefined();
    });

    it('should ignore whitespace-only edits and treat empty and missing alike', () => {
      expect(provenanceToSave(review2, proposed, {...proposed, description: '  Written by a model.  '}).fieldOrigins).toHaveProperty(
        'description',
      );
      expect(provenanceToSave({fieldOrigins: {isbn: 'LOOKUP'}}, {isbn: null}, {isbn: undefined}).fieldOrigins).toEqual({
        isbn: 'LOOKUP',
      });
    });

    it('should return nothing when there is no review, or no proposal for the field', () => {
      expect(provenanceToSave(null, proposed, proposed)).toEqual({fieldOrigins: {}, fieldSources: {}});
      expect(provenanceToSave(review2, {title: 'x'}, {title: 'x'}).fieldOrigins).toEqual({});
    });
  });
});
