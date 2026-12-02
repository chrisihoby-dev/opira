import {TestBed} from '@angular/core/testing';
import {signal} from '@angular/core';
import {Subject} from 'rxjs';
import {CollectionProgressService} from './collection-progress.service';
import {CollectionService} from './collection.service';
import {SupabaseService} from './supabase.service';
import {CollectionSessionResponse} from './dtos/scrapper/collection.dto';
import {CollectionSessionProgressPayload} from './dtos/scrapper/collection-progress.dto';

describe('CollectionProgressService where a session ran', () => {
  let service: CollectionProgressService;
  let progress$: Subject<CollectionSessionProgressPayload>;

  const response: CollectionSessionResponse = {
    id: 'sess-1',
    type: 'API',
    dataSource: 'GUTENBERG',
    searchText: 'Dickens',
    status: 'IN_PROGRESS',
    startedAt: '2026-11-04T10:00:00Z',
    totalHarvested: 93,
    totalScraped: 10,
    totalSuccess: 10,
    totalFailure: 0,
    externalErrors: 0,
    isHarvestingComplete: true,
    build: 'eddc036f (dirty)',
  };

  const message = (extra: Partial<CollectionSessionProgressPayload>): CollectionSessionProgressPayload => ({
    status: 'IN_PROGRESS',
    totalHarvested: 93,
    totalScraped: 20,
    totalSuccess: 20,
    totalFailure: 0,
    externalErrors: 0,
    isHarvestingComplete: true,
    ...extra,
  });

  const tracked = () => service.activeSessions().find((s) => s.id === 'sess-1');

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        CollectionProgressService,
        {provide: SupabaseService, useValue: {session: signal({access_token: 'token'})}},
        {provide: CollectionService, useValue: {}},
      ],
    });
    service = TestBed.inject(CollectionProgressService);
    progress$ = new Subject<CollectionSessionProgressPayload>();
    vi.spyOn(service, 'streamProgress').mockReturnValue(progress$.asObservable());
  });

  it('should carry the build of a session loaded from the API', () => {
    const state = service.mapToIntegrationState(response);

    expect(state.build).toBe('eddc036f (dirty)');
  });

  it('should stay empty for a session that never recorded it', () => {
    const state = service.mapToIntegrationState({...response, build: null});

    expect(state.build).toBeNull();
  });

  it('should pick it up from the live stream once the server has recorded it', () => {
    service.trackSession('sess-1', 'API', 'GUTENBERG', 'Gutenberg', 'Dickens');
    expect(tracked()?.build).toBeUndefined();

    progress$.next(message({build: 'eddc036f (dirty)'}));

    expect(tracked()?.build).toBe('eddc036f (dirty)');
  });

  it('should keep it when a later message does not mention it', () => {
    service.trackSession('sess-1', 'API', 'GUTENBERG', 'Gutenberg', 'Dickens');
    progress$.next(message({build: 'eddc036f'}));

    progress$.next(message({totalScraped: 30}));

    expect(tracked()?.processedCount).toBe(30);
    expect(tracked()?.build).toBe('eddc036f');
  });

  it('should clear it when the server reports it as unknown, as after a resume on a worker without build information', () => {
    service.trackSession('sess-1', 'API', 'GUTENBERG', 'Gutenberg', 'Dickens');
    progress$.next(message({build: 'eddc036f'}));

    progress$.next(message({build: null}));

    expect(tracked()?.build).toBeNull();
  });
});
