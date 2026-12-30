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

  it('should read when the session started, in the format the scraper sends and Safari refuses', () => {
    class StrictDate extends Date {
      constructor(value: string) {
        super(value.endsWith('Z') ? value : Number.NaN);
      }
    }
    vi.stubGlobal('Date', StrictDate);

    const state = service.mapToIntegrationState({...response, startedAt: '2026-12-30 16:18:35 UTC'});
    vi.unstubAllGlobals();

    expect(state.timestamp.toISOString()).toBe('2026-12-30T16:18:35.000Z');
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

describe('CollectionProgressService and the session token', () => {
  const TOKEN = 'SESSION-TOKEN';

  class FakeSocket {
    static readonly CONNECTING = 0;
    static readonly OPEN = 1;
    readonly readyState = FakeSocket.OPEN;
    onmessage?: (event: {data: string}) => void;
    onerror?: (event: {type: string; target: FakeSocket}) => void;
    onclose?: (event: {code: number; reason: string; wasClean: boolean}) => void;

    constructor(readonly url: string) {
      opened.push(this);
    }

    close(): void {
      this.onclose?.({code: 1006, reason: '', wasClean: false});
    }
  }

  let opened: FakeSocket[];
  let written: string[];

  beforeEach(() => {
    vi.stubGlobal('WebSocket', FakeSocket);
    opened = [];
    written = [];
    for (const method of ['log', 'info', 'debug', 'warn', 'error'] as const) {
      // Objects are written out too: the console of a browser shows what they hold.
      vi.spyOn(console, method).mockImplementation((...args: unknown[]) => {
        written.push(args.map((arg) => (arg instanceof Error ? String(arg) : JSON.stringify(arg))).join(' '));
      });
    }
    TestBed.configureTestingModule({
      providers: [
        CollectionProgressService,
        {provide: SupabaseService, useValue: {session: signal({access_token: TOKEN})}},
        {provide: CollectionService, useValue: {}},
      ],
    });
    TestBed.inject(CollectionProgressService).trackSession('sess-1', 'API', 'GUTENBERG', 'Gutenberg', 'Dickens');
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  it('should send the token in the address and keep it out of the console', () => {
    expect(opened[0].url).toContain(`?token=${TOKEN}`);
    expect(written.join('\n')).toContain('sess-1');
    expect(written.join('\n')).not.toContain(TOKEN);
  });

  it('should keep it out of the console when the connection fails', () => {
    opened[0].onerror?.({type: 'error', target: opened[0]});

    expect(written.join('\n')).toContain('WebSocket connection error');
    expect(written.join('\n')).not.toContain(TOKEN);
  });

  it('should not write the messages it receives', () => {
    opened[0].onmessage?.({data: JSON.stringify({status: 'PAUSED', pauseReason: 'MESSAGE-CONTENT'})});

    expect(written.join('\n')).not.toContain('MESSAGE-CONTENT');
  });
});
